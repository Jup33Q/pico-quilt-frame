package com.pico.quilt.app.net

import android.content.Context
import android.util.Log
import com.pico.quilt.app.core.ParallaxCore
import com.pico.quilt.app.core.QuiltMemoryPolicy
import com.pico.quilt.app.core.VariantRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.security.MessageDigest

/**
 * QuiltController — app-level glue for M1.1/M1.2: owns the receiver thread,
 * the album data layer (received-quilt registry), and the UI state stream.
 *
 * Pure protocol logic lives in [QuiltTransport] (JVM-tested by ProtocolTest);
 * this class is Android glue (Context, logcat, StateFlow).
 */
object QuiltController {

    private const val TAG = "QuiltController"

    /** Link/receive lifecycle; the UI derives syncing/offline/✓ feedback from it. */
    enum class Phase { IDLE, CONNECTING, RECEIVING, VERIFIED, ERROR }

    /**
     * UI snapshot of one receive: phase + the verified [manifest]/[file] pair
     * (both null until MANIFEST/DONE arrive), progress bytes, error message.
     * The stage collects [state] and attaches the quilt on VERIFIED.
     */
    data class UiState(
        val phase: Phase = Phase.IDLE,
        val manifest: QuiltManifest? = null,
        val file: File? = null,
        val receivedBytes: Long = 0,
        val error: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    /**
     * Last-tap-wins queue (switch-speedup §1-5, user 2026-12-17 13:5x): while a
     * transfer is in flight, new requests are NOT dropped (the old guard did —
     * "快按 ◁▷/行点击无响应" root cause); the LATEST name is kept here and
     * started (single stream, no batching) as soon as the current one verifies.
     * UI reads this for the queued state of the transfer progress icon.
     */
    private val _pending = MutableStateFlow<String?>(null)
    val pending: StateFlow<String?> = _pending.asStateFlow()

    @Volatile
    private var pendingName: String? = null

    /** True while the async cache-sha256 check runs (guards against overlap). */
    @Volatile
    private var checkingCache = false

    /**
     * Single-owner PICO-side memory policy (switch-speedup §1-6 design):
     * L0 album refs / L1 current budgets / L2 neighbour refs + degrade ladder.
     * PURE Kotlin — JVM-unit-tested by QuiltMemoryPolicyTest. The renderer
     * reads the byte budgets (decodedTiles/tileTextures eviction); this object
     * owns the window (onSwitch) and the prefetch gate (canPrefetch).
     */
    val memoryPolicy = QuiltMemoryPolicy()

    /** Name the window peeked as the likely next quilt (refs only; see step()). */
    @Volatile
    var peekedNextName: String? = null
        private set

    /** Last quilt that reached VERIFIED (window "previous" source). */
    @Volatile
    private var lastVerifiedName: String? = null

    /**
     * Hook the stage sets so a verified switch can trigger the (budget-gated)
     * neighbour prefetch in the renderer. Kept as a hook to avoid a
     * controller → renderer dependency (the renderer owns the tile caches).
     */
    @Volatile
    var neighborPrefetchHook: ((nextName: String) -> Unit)? = null

    /**
     * Live album state for the quilt-selection panel (M1.3): entries come from
     * the sender's LIST frame (album mode bound to ~/Desktop/images), refreshed
     * by the stage on entry and by the watchdog every tick.
     */
    data class AlbumUiState(
        val items: List<AlbumItem> = emptyList(),
        val loading: Boolean = false,
        val error: String? = null,
        val lastProbeAt: Long = 0,
    )

    private val _album = MutableStateFlow(AlbumUiState())
    val album: StateFlow<AlbumUiState> = _album.asStateFlow()

    /**
     * Received-quilt registry entry (file + cached manifest).
     *
     * Audit note (CODE_REVIEW.md B3): the legacy comment claimed "M1.3 UI
     * reads this" — stale: the dropdown reads the sender's LIST via the
     * [album] StateFlow, not this local registry. [album] below is likewise
     * unreferenced since the design pass. Kept as the on-device cache API
     * (verification affordance); removal deferred to a semantic-change pass.
     */
    data class AlbumEntry(val manifest: QuiltManifest, val file: File)

    private var appContext: Context? = null

    /** Last quilt name requested (panel selection or watchdog resync target). */
    @Volatile
    var lastRequestedName: String? = null
        private set

    /**
     * Sender endpoint. 10.0.2.2 is the Android-emulator convention for the
     * Mac host loopback (PLAN §2, verified M1.1) — correct ONLY on the
     * emulator. A physical headset cannot reach the Mac via 10.0.2.2, so
     * files/sender-host.txt (one line: the Mac's LAN address) overrides it
     * at init (PLAN §7-46/47, CODE_REVIEW.md B6); absent/empty ⇒ DEFAULT_HOST.
     * Change the file, then restart the app (read once at init).
     */
    var host: String = DEFAULT_HOST

    /** Emulator loopback default; real devices override via sender-host.txt. */
    const val DEFAULT_HOST = "10.0.2.2"

    /** Sender-host override file name under filesDir. */
    const val HOST_OVERRIDE_FILE = "sender-host.txt"

    /**
     * Pure host resolution (unit-tested by HostOverrideTest): the trimmed
     * override wins when non-empty; null/blank falls back to [default]
     * (emulator loopback). No validation beyond trim — a malformed host
     * fails fast at connect time with a clear socket error.
     */
    internal fun resolveHostOverride(raw: String?, default: String): String =
        raw?.trim()?.takeIf { it.isNotEmpty() } ?: default

    /** Read files/sender-host.txt once at init (restart required after edits). */
    private fun loadHostOverride() {
        val raw = runCatching { File(cacheDir(), HOST_OVERRIDE_FILE).readText() }.getOrNull()
        val resolved = resolveHostOverride(raw, DEFAULT_HOST)
        if (resolved != DEFAULT_HOST) Log.i(TAG, "sender host override: $resolved (files/$HOST_OVERRIDE_FILE)")
        host = resolved
    }

    /** Sender TCP port (quilt-sender default). */
    var port: Int = 47654

    /** Capture the application context (must run before composition — see SpatialApplication). */
    fun init(context: Context) {
        appContext = context.applicationContext
        loadPlayMode()
        loadHostOverride()
    }

    private fun cacheDir(): File =
        (appContext ?: error("QuiltController.init(context) not called")).filesDir

    private fun quiltsDir(): File =
        File(cacheDir(), "quilts").apply { mkdirs() }

    /**
     * Current local album (sorted by name); manifests persisted as
     * <name>.json next to each file in files/quilts/.
     *
     * Unreferenced since the design pass (CODE_REVIEW.md B3) — the UI reads
     * the sender LIST via [album] StateFlow; this is the on-device cache
     * view kept for verification/future offline use.
     */
    fun album(): List<AlbumEntry> {
        val dir = quiltsDir()
        val files = dir.listFiles { f -> f.isFile && !f.name.endsWith(".json") } ?: return emptyList()
        return files.mapNotNull { f ->
            val json = File(dir, "${f.name}.json")
            if (!json.isFile) return@mapNotNull null
            runCatching { AlbumEntry(QuiltManifest.fromJson(json.readText()), f) }.getOrNull()
        }.sortedBy { it.manifest.name }
    }

    private fun lastQuiltMarker(): File = File(cacheDir(), "last-quilt.txt")

    /**
     * Restore the last received quilt from the local cache (no network needed):
     * marker name + cached file + cached manifest must all exist. Sets the UI
     * state to VERIFIED so the stage attaches it; returns false when nothing
     * is restorable (first run, or cache pruned).
     */
    fun restoreLast(): Boolean {
        val name = runCatching { lastQuiltMarker().readText().trim() }.getOrNull()
        if (name.isNullOrEmpty()) return false
        val file = File(quiltsDir(), name)
        val json = File(quiltsDir(), "$name.json")
        if (!file.isFile || !json.isFile) return false
        val manifest = runCatching { QuiltManifest.fromJson(json.readText()) }.getOrNull() ?: return false
        Log.i(TAG, "restoring last quilt from cache: $name (${file.length()} bytes)")
        _state.value = UiState(
            phase = Phase.VERIFIED,
            manifest = manifest,
            file = file,
            receivedBytes = file.length(),
        )
        return true
    }

    /**
     * Start a receive from host:port. Runs on a background thread; updates
     * [state]. Returns immediately. One call = one quilt transfer.
     *
     * @param name album-mode selection (M1.3): sent as REQUEST {"name":X};
     *   null keeps the legacy behaviour (--file sender auto-sends file[0]
     *   without a REQUEST; an album-mode sender waits for REQUEST, so a null
     *   name against album mode times out — callers should probe first).
     */
    @Synchronized
    fun startReceive(name: String? = null) {
        val current = _state.value
        if (current.phase == Phase.CONNECTING || current.phase == Phase.RECEIVING) {
            Log.i(TAG, "receive already in progress, ignoring")
            return
        }
        if (name != null) lastRequestedName = name
        val requestJson = name?.let { MiniJson.stringify(mapOf("name" to it)) }
        _state.value = UiState(phase = Phase.CONNECTING)
        Thread {
            val transport = QuiltTransport(host, port)
            try {
                _state.value = _state.value.copy(phase = Phase.RECEIVING)
                Log.i(TAG, "connecting to $host:$port … (name=${name ?: "<auto>"})")
                val received = transport.receive(
                    cacheDir = cacheDir(),
                    requestJson = requestJson,
                    listener = object : QuiltTransport.Listener {
                        override fun onHello(json: String) {
                            Log.i(TAG, "HELLO $json")
                        }

                        override fun onManifest(manifest: QuiltManifest) {
                            Log.i(
                                TAG,
                                "MANIFEST ${manifest.name} ${manifest.cols}x${manifest.rows} " +
                                    "tile ${manifest.tileWidth}x${manifest.tileHeight} " +
                                    "nMax ${manifest.nMax} bytes ${manifest.byteLength} " +
                                    "sha256 ${manifest.sha256}",
                            )
                            _state.value = _state.value.copy(manifest = manifest)
                        }

                        override fun onProgress(receivedBytes: Long, totalBytes: Long) {
                            _state.value = _state.value.copy(
                                receivedBytes = receivedBytes,
                            )
                        }

                        override fun onDone(received: ReceivedQuilt) {
                            // persist manifest next to the file (album registry)
                            File(quiltsDir(), "${received.manifest.name}.json")
                                .writeText(QuiltManifest.toJsonString(received.manifest))
                            // last-quilt marker: startup auto-restore (M1.3 fix:
                            // after an emulator/app restart the opening stayed
                            // blank because nothing was ever re-attached)
                            runCatching { lastQuiltMarker().writeText(received.manifest.name) }
                            Log.i(
                                TAG,
                                "RECEIVED ${received.manifest.name} ${received.bytesReceived} bytes " +
                                    "sha256 OK → ${received.file.absolutePath}",
                            )
                            _state.value = UiState(
                                phase = Phase.VERIFIED,
                                manifest = received.manifest,
                                file = received.file,
                                receivedBytes = received.bytesReceived,
                            )
                        }

                        override fun onError(stage: String, message: String) {
                            Log.e(TAG, "ERROR [$stage] $message")
                        }
                    },
                )
                // onDone already set VERIFIED state; nothing else to do.
            } catch (e: Exception) {
                Log.e(TAG, "receive failed: ${e.message}", e)
                _state.value = _state.value.copy(
                    phase = Phase.ERROR,
                    error = "${e.javaClass.simpleName}: ${e.message}",
                )
            }
        }.apply { this.name = "quilt-receive"; isDaemon = true }.start()
    }

    /**
     * Synchronous album probe (M1.3): connect → REQUEST {"list":true} → LIST.
     * Runs on the caller's thread (wrap in Dispatchers.IO); updates [album]
     * on success; throws on any socket/protocol error (watchdog/stage retry).
     */
    @Throws(Exception::class)
    fun requestAlbumNow(): List<AlbumItem> {
        // design pass (P0-6): expose loading/error for the dropdown state
        // machine; only flag loading while the list is still empty so the
        // 10 s watchdog probes never flicker an open list.
        if (_album.value.items.isEmpty()) {
            _album.value = _album.value.copy(loading = true, error = null)
        }
        val items = try {
            QuiltTransport(host, port).requestAlbum()
        } catch (e: Exception) {
            _album.value = _album.value.copy(
                loading = false,
                error = e.message ?: e.javaClass.simpleName,
            )
            throw e
        }
        _album.value = AlbumUiState(
            items = items,
            lastProbeAt = System.currentTimeMillis(),
        )
        Log.i(TAG, "album probe OK: ${items.size} entries")
        return items
    }

    /** Cached quilt file for [name], or null when never received on this device. */
    fun cachedFile(name: String): File? =
        File(quiltsDir(), name).takeIf { it.isFile }

    // ── watchdog (M1.3 acceptance: kill sender → auto resync) ───────────────

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var watchdogJob: Job? = null

    /**
     * Start the connection watchdog (idempotent): every [intervalMs] probe the
     * sender with a LIST request. Probe failure ⇒ phase=ERROR and, when a quilt
     * was previously requested, automatic `startReceive(lastRequestedName)` —
     * the kill-sender-then-resync M1.3 acceptance path. A legacy --file sender
     * answers HELLO instead of LIST: treated as "alive, not album mode"
     * (logged, no ERROR) so both sender modes coexist.
     */
    fun startWatchdog(intervalMs: Long = 10_000) {
        if (watchdogJob != null) return
        watchdogJob = scope.launch {
            Log.i(TAG, "watchdog started (interval ${intervalMs}ms)")
            while (isActive) {
                delay(intervalMs)
                val phase = _state.value.phase
                if (phase == Phase.CONNECTING || phase == Phase.RECEIVING) continue
                runCatching { requestAlbumNow() }
                    .onSuccess {
                        // sender came back after a failure: re-sync the last
                        // requested quilt (kill-sender-then-restart acceptance)
                        if (_state.value.phase == Phase.ERROR) {
                            lastRequestedName?.let { startReceive(it) }
                        }
                    }
                    .onFailure { e ->
                        val msg = e.message ?: "unknown"
                        if (msg.contains("expected LIST")) {
                            Log.i(TAG, "watchdog: legacy --file sender (no LIST); not album mode, skip")
                            return@onFailure
                        }
                        Log.w(TAG, "watchdog: sender unreachable ($msg) → ERROR" +
                            (lastRequestedName?.let { ", resync '$it'" } ?: ""))
                        _state.value = _state.value.copy(
                            phase = Phase.ERROR,
                            error = "watchdog: $msg",
                        )
                        lastRequestedName?.let { startReceive(it) }
                    }
            }
        }
    }

    /**
     * Sanity check used by the M1.2 HUD/verification: derive the M0.1 numbers
     * for a manifest (dynamic nMax rule) so logcat can cross-check against the
     * Mac sender's printed manifest.
     *
     * Audit note (CODE_REVIEW.md B2): currently unreferenced — the runtime
     * HUD reads ParallaxCore.nMax directly via renderer.hudText(). Kept as a
     * verification affordance; removal deferred to a semantic-change pass.
     */
    fun nMaxOf(manifest: QuiltManifest): Int =
        ParallaxCore.nMax(manifest.cols, manifest.rows)

    // ── transport playback order (M1.3+, Apple-Music-style frame controls) ───

    /** Transport-bar playback order; persisted in files/quilt-pref.json. */
    enum class PlayMode { SEQUENTIAL, SHUFFLE }

    private val _playMode = MutableStateFlow(PlayMode.SEQUENTIAL)
    val playMode: StateFlow<PlayMode> = _playMode.asStateFlow()

    private fun prefFile(): File = File(cacheDir(), "quilt-pref.json")

    /** Flip SEQUENTIAL⇄SHUFFLE and persist (mode + current interval). */
    fun togglePlayMode() {
        val next =
            if (_playMode.value == PlayMode.SEQUENTIAL) PlayMode.SHUFFLE else PlayMode.SEQUENTIAL
        _playMode.value = next
        runCatching {
            prefFile().writeText(
                MiniJson.stringify(
                    mapOf("mode" to next.name, "intervalMs" to _intervalMs.value),
                ),
            )
        }
        Log.i(TAG, "play mode → $next")
    }

    /** Load persisted mode/interval at init (interval only if >= 5 s). */
    fun loadPlayMode() {
        val obj = runCatching { MiniJson.parseObject(prefFile().readText()) }.getOrNull()
            ?: return
        if (obj["mode"] == PlayMode.SHUFFLE.name) _playMode.value = PlayMode.SHUFFLE
        (obj["intervalMs"] as? Number)?.toLong()?.let { ms ->
            if (ms >= 5_000) _intervalMs.value = ms
        }
    }

    // ── design pass: auto-play carousel + navigation (pure, unit-tested) ─────

    private val _intervalMs = MutableStateFlow(20_000L)
    /** Carousel interval in ms (persisted; UI chips offer 10/20/30/60 s). */
    val carouselInterval: StateFlow<Long> = _intervalMs.asStateFlow()

    private val _autoPlay = MutableStateFlow(false)
    /** Whether the auto-play carousel job is running. */
    val autoPlay: StateFlow<Boolean> = _autoPlay.asStateFlow()
    private var autoPlayJob: Job? = null

    /** Set the carousel interval (ignores < 5 s to keep the job sane) + persist. */
    fun setCarouselInterval(ms: Long) {
        if (ms < 5_000) return
        _intervalMs.value = ms
        runCatching {
            prefFile().writeText(
                MiniJson.stringify(
                    mapOf("mode" to _playMode.value.name, "intervalMs" to ms),
                ),
            )
        }
        Log.i(TAG, "carousel interval → ${ms}ms")
    }

    /** Start/stop the auto-play job (each tick = [step] 1, honouring play mode). */
    fun toggleAutoPlay() {
        val next = !_autoPlay.value
        _autoPlay.value = next
        autoPlayJob?.cancel()
        if (next) {
            autoPlayJob = scope.launch {
                Log.i(TAG, "auto-play started (interval ${_intervalMs.value}ms)")
                while (isActive) {
                    delay(_intervalMs.value)
                    step(1)
                }
            }
        } else {
            Log.i(TAG, "auto-play stopped")
        }
    }

    /**
     * Sequential/shuffle navigation (design pass: single source of truth, also
     * used by the auto-play carousel). Sequential wraps in LIST order; shuffle
     * picks a random index != current. No-op on an empty album.
     */
    fun step(delta: Int) {
        val names = _album.value.items.map { it.name }
        val current = names.indexOfFirst { it == _state.value.manifest?.name }
        val next = pickNextIndex(
            current,
            names.size,
            delta,
            _playMode.value == PlayMode.SHUFFLE,
        ) { n -> kotlin.random.Random.nextInt(n) }
        if (next >= 0) startReceive(names[next])
    }

    /**
     * Pure index math for [step]: returns the next index in [size], or -1 when
     * empty. [rand] yields values in 0 until [size] (shuffle path).
     */
    internal fun pickNextIndex(
        current: Int,
        size: Int,
        delta: Int,
        shuffle: Boolean,
        rand: (Int) -> Int,
    ): Int {
        if (size <= 0) return -1
        if (shuffle) {
            if (size < 2) return 0
            var i = current
            while (i == current) i = rand(size)
            return i
        }
        val base = if (current < 0) 0 else current
        return ((base + delta) % size + size) % size
    }

    // ── variant registry (M1.3, user constraint ②) ──────────────────────────

    /**
     * Stitch-direction registry loaded from assets/quilt-variants.json (copy of
     * mac2pico/quilt-variants.json, truth source: tools/detect-variant.py).
     * Loaded once; empty map if assets missing (everything then renders
     * canonical, logged).
     */
    val variants: Map<String, VariantRegistry.Variant> by lazy {
        val ctx = appContext ?: run {
            Log.w(TAG, "variant registry: context not initialised, using canonical")
            return@lazy emptyMap()
        }
        runCatching {
            ctx.assets.open("quilt-variants.json").bufferedReader().use { it.readText() }
        }.mapCatching { VariantRegistry.parse(it) }.onFailure {
            Log.e(TAG, "variant registry load failed, using canonical", it)
        }.getOrDefault(emptyMap()).also {
            Log.i(TAG, "variant registry loaded: ${it.size} entries")
        }
    }

    /** M0.1 flips for a quilt name (registry lookup; canonical fallback logged). */
    fun flipsFor(name: String): ParallaxCore.Flips {
        val v = variants[name]
        if (v == null) Log.w(TAG, "no variant registry entry for '$name' → canonical (NONE)")
        else Log.i(TAG, "variant '$name' = $v → flips ${VariantRegistry.flipsFor(v)}")
        return VariantRegistry.flipsForName(name, variants)
    }
}
