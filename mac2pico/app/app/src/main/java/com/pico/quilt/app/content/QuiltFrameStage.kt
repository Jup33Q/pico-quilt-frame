package com.pico.quilt.app.content

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.core.container.getSelfSpaceState
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.tracking.hmd.HMDPose
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.stereoImage.StereoImage
import com.pico.spatial.ui.design.stereoImage.TextureLayout
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectTapGestures
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.ui.platform.Material
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.StageStyle
import com.pico.quilt.app.IMMERSIVE_STAGE_ID
import com.pico.quilt.app.net.QuiltController
import com.pico.quilt.app.platform.NativeEyeProbe
import com.pico.quilt.app.render.QuiltFrameRenderer
import com.pico.quilt.app.core.VariantRegistry
import com.pico.quilt.app.core.QuiltMemoryPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * QuiltFrameStage — M1.2 fully-virtual Stage picture frame.
 *
 * HMD tracking (HMDTrackingProvider.dataFlow) → HeadPoseParallax (yaw→n,
 * pitch→roll; vertical never moves n) → QuiltFrameRenderer (two-neighbour ADD
 * blend over black + in-plane roll + HUD). The quilt arrives via
 * QuiltController (M1.1 TCP link from the Mac sender).
 *
 * M1.3 additions (user constraints ①④): tap on the frame (collider entity
 * "quilt-tap" + detectTapGestures targetedToEntity) toggles the album dropdown
 * listing the sender's album (REQUEST/LIST bound to ~/Desktop/images); picking
 * an entry runs startReceive(name). A watchdog probes the sender every 10 s and
 * auto-resyncs the last requested quilt after a sender restart.
 *
 * Design pass (2026-12-16, skills/pico-quilt-design.md): transport bar /
 * dropdown / HUD rebuilt on the QuiltTokens design system — vector icons,
 * type scale, unified 440 dp width + 20 dp card radius + glass surface, row
 * thumbnails, variant chips, current-row accent, HUD dedup with a dev-mode
 * debug toggle behind the (…) menu, syncing/offline state feedback, auto-play
 * carousel, idle fade, open animation, footer page counter + scroll bar.
 * 2D UI only: parallax math and the Mixed-VST blend architecture untouched.
 */
@Composable
fun QuiltFrameStage() {
    val quiltState by QuiltController.state.collectAsState()
    val albumState by QuiltController.album.collectAsState()
    val playMode by QuiltController.playMode.collectAsState()
    val autoPlay by QuiltController.autoPlay.collectAsState()
    val intervalMs by QuiltController.carouselInterval.collectAsState()
    val renderer = remember { QuiltFrameRenderer() }
    val context = LocalContext.current
    // D1 dual-mode toggle (HMD_EYE_DESIGN §2): the transport-bar fullspace
    // button opens the non-default Stage (Full Space) via the SpatialNavigator.
    val spatialNavigator = LocalSpatialNavigator.current
    val coroutineScope = rememberCoroutineScope()

    // ── M1.3 panel visibility + design-pass menus ────────────────────────────
    // Test affordance (design-pass evidence, 2026-12-16): the marker file
    // files/demo-open-dropdown.txt holds a space-separated mode list at
    // composition ("dropdown" / "settings" / "debug"), letting screenshots
    // capture open states without the (environment-flaky) injected tap
    // pipeline. Delete the marker for the normal closed-chrome state.
    val demoModes = runCatching {
        java.io.File(context.filesDir, "demo-open-dropdown.txt").readText()
    }.getOrDefault("")
    var panelOpen by remember { mutableStateOf(demoModes.contains("dropdown")) }
    var settingsOpen by remember { mutableStateOf(demoModes.contains("settings")) }
    var debugHud by remember { mutableStateOf(demoModes.contains("debug")) }

    // ── S1 双目探针 v3（2026-12-17，per-eye 动态化；ACTIVATION §1-4）─────────
    // ⚠️ PROTECTED — 双目视差 (binocular stereo)：用户确认在用的功能
    //    （"深度自然正确"/"现在好了"，2026-12-17）。下方 stereoProbe marker 读取、
    //    本 poll 循环、以及本文件底部 id="stereo" 的 AttachmentPanel + 定位，都是
    //    双目视差链路的一部分——**勿删勿改，需改先停报**。marker
    //    files/demo-stereo.txt 是产品依赖（不是可随手清的测试钩子）：删了它双目
    //    效果就消失（上一阶段收工清理 marker 时正是这样丢的）。详见 StereoProbe.kt
    //    顶部 banner + CODE_REVIEW.md §6。
    // marker files/demo-stereo.txt 开启 StereoImage(SideBySide) 面板。v3 =
    // v2 的静态 ±1 视图对升级为**动态 per-eye 对**：每眼水平视角
    // θ_eye = head yaw ± atan(IPD/2/视距)（PerEyeParallax P1 路线），
    // n_eye 复用 HeadPoseParallax.viewNumberFromYaw（M0 数学只读）；每半仍
    // = 单个 raster 视图格（ParallaxCore.viewNumberToRaster，无网格拼贴）。
    // 合成/路由逻辑收拢在 StereoProbe（Shared + Immersive 双落点共用）。
    // 面板实体置于相框正前方 (0,0,0.15)：per-eye 路由存在 ⇒ 双目深度分离；
    // 无路由 ⇒ 一张平贴相框的拼接卡片。官方 TextureLayout 文档：SideBySide
    // =「left and right eye images arranged side by side」。
    val stereoProbe = runCatching {
        java.io.File(context.filesDir, StereoProbe.MARKER_FILE).readText()
    }.getOrDefault("")
    var stereoBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var stereoPair by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(stereoProbe, quiltState.file, quiltState.manifest) {
        // ── stale-cache fix (2026-12-17 §1；受保护代码的用户批准改动，视觉语义不变) ──
        // 本 effect 以 quiltState.file/manifest 为键，每次切换 quilt 都会重启。
        // StereoProbe 的两级缓存只按**视图号**做键、跨切换常驻 ⇒ 切换后头没动 ⇒
        // per-eye 对不变 ⇒ pairChanged 误判「没变」+ 缓存命中旧 quilt 合成图/tile
        // （用户报「切换 quilt 后视差不跟着换」的根因）。因此：
        //   ① invalidateCache() 清空旧 quilt 的合成/半块缓存（并 bump epoch，
        //      令旧 quilt 在途构建无法回填——见 StereoProbe.cacheEpoch）；
        //   ② stereoPair = null ⇒ 新 quilt 首个 poll 必过 pairChanged 门控、必重建；
        //   ③ stereoBitmap = null ⇒ 首个重建完成前不残留旧 quilt 的立体图——短暂
        //      空窗期显示的是新 quilt 的 mono 渲染（与 mono 管线切 quilt 清
        //      decodedTiles/tileTextures 的行为一致；残留旧立体恰是用户所报 bug）。
        StereoProbe.invalidateCache()
        stereoPair = null
        stereoBitmap = null
        val file = quiltState.file
        val manifest = quiltState.manifest
        if (stereoProbe.isEmpty() || file == null || manifest == null) return@LaunchedEffect
        // ── flips race fix (2026-12-17 15:0x, user report "视差的左右反了") ──
        // Derive the flips from THIS effect's own manifest — the same registry
        // source the attach effect uses — instead of reading renderer.flips.
        // WHY: this effect (declared first) restarts on every quilt change and
        // its first poll iteration can build BEFORE the attach effect updates
        // renderer.flips for the new quilt ⇒ the stereo was composited with
        // the PREVIOUS quilt's flips; on a canonical↔reversed180 boundary the
        // raster mirrors ⇒ left/right-reversed stereo (logcat evidence:
        // "stereo v3" raster coords in the same millisecond as the variant
        // flip log, one generation stale). Capturing once per effect run also
        // keeps flipsFor() out of the 100 ms poll loop.
        val stereoFlips = QuiltController.flipsFor(manifest.name)
        var lastBuildAt = 0L
        // Diagnostic polling loop: rebuild only when the per-eye cell pair
        // changes AND the min-interval gate passed (decode+PNG round-trip is
        // ~100-300 ms/tile; product code never runs this path).
        while (true) {
            val pair = StereoProbe.perEyeIntPair(
                renderer.dyawRightRad, manifest.cols, manifest.rows, renderer.headCfg,
            )
            val now = System.currentTimeMillis()
            if (
                pair != null &&
                StereoProbe.pairChanged(stereoPair, pair) &&
                now - lastBuildAt >= StereoProbe.MIN_REBUILD_INTERVAL_MS
            ) {
            val bmp = StereoProbe.buildBitmap(
                file, manifest, stereoFlips, pair.first, pair.second,
            )
                if (bmp != null) {
                    stereoPair = pair
                    stereoBitmap = bmp
                    lastBuildAt = System.currentTimeMillis()
                }
            }
            delay(StereoProbe.POLL_INTERVAL_MS)
        }
    }

    // ── §1-2 native per-eye spike (marker-gated; 收工删 marker) ───────────────
    // Shared Space landing: runs once on entry WITHOUT any headset interaction
    // (fastest dlopen/symbol/read-only-call verdict; the Spatial SDK XR
    // session is present here too, with HMDTrackingProvider in
    // NOT_IN_FULL_SPACE state). The immersive stage repeats it in Full Space
    // (emitting providers = the real coexistence condition).
    val eyeNativeMode = runCatching {
        java.io.File(context.filesDir, NativeEyeProbe.MARKER_FILE).readText().trim()
    }.getOrDefault("")
    LaunchedEffect(eyeNativeMode) {
        if (eyeNativeMode.isEmpty()) return@LaunchedEffect
        android.util.Log.i("QuiltFrame", "shared eyenative marker mode=$eyeNativeMode — running probe")
        runCatching { NativeEyeProbe.runProbe(context, eyeNativeMode) }
            .onFailure { android.util.Log.w("QuiltFrame", "shared eyenative probe threw: ${it.message}") }
    }

    // ── §2 frame lighting A/B knob（marker files/frame-light.txt，收工删）─────
    // "nolight" ⇒ 跳过合成 DirectionalLight（验证系统/room IBL 在 Shared Space
    // 下是否已给 PBR 相框供光）；缺省 ⇒ 合成光开启。
    val frameLightMarker = runCatching {
        java.io.File(context.filesDir, "frame-light.txt").readText()
    }.getOrDefault("")
    renderer.syntheticLightEnabled = !frameLightMarker.contains("nolight")

    // ── D1 Full Space auto-open test affordance（收工删 marker）───────────────
    // marker files/demo-fullspace.txt ⇒ 启动后自动 openStage(immersive, Mixed)，
    // 免 UI tap 进入 Full Space 做 R1/R2/R3 + HMD per-frame + native/eye DIAG
    // 的无人值守实证（与 demo-open-dropdown 同类的测试钩子）。产品路径仍是
    // transport bar 的 fullspace 图标。
    val autoFullspace = runCatching {
        java.io.File(context.filesDir, "demo-fullspace.txt").readText().trim()
    }.getOrDefault("")
    LaunchedEffect(autoFullspace) {
        if (autoFullspace.isEmpty()) return@LaunchedEffect
        delay(1500) // scene settle before the space switch
        android.util.Log.i(
            "QuiltFrame",
            "marker auto-fullspace: openStage($IMMERSIVE_STAGE_ID, Mixed)",
        )
        coroutineScope.launch {
            val r = spatialNavigator.openStage(
                id = IMMERSIVE_STAGE_ID,
                style = StageStyle.Mixed,
            )
            android.util.Log.i("QuiltFrame", "marker auto-fullspace openStage result=$r")
        }
    }

    // ── design pass: idle fade of the chrome (P1-8), poked by any input ─────
    var chromeAlpha by remember { mutableStateOf(1f) }
    var lastPokeAt by remember { mutableStateOf(System.currentTimeMillis()) }
    val poke: () -> Unit = { lastPokeAt = System.currentTimeMillis() }
    var lastQuat by remember { mutableStateOf(Quat.identity()) }

    // ── HMD tracking ─────────────────────────────────────────────────────────
    val hmdTrackingProvider = remember { HMDTrackingProvider() }
    val hmdTrackingData by hmdTrackingProvider.dataFlow.collectAsState(
        initial = HMDTrackingData(HMDPose(Vector3.ZERO, Quat.identity()), 0L),
    )
    DisposableEffect(hmdTrackingProvider) {
        hmdTrackingProvider.start()
        onDispose { hmdTrackingProvider.stop() }
    }

    // ── Shared Space 重构实证（SHARESPACE_DESIGN §3 R5）：空间状态一次 ────────
    // WindowContainer ⇒ Shared Space（多应用共存）；Stage ⇒ Full Space（独占）。
    // 官方 SpaceState 规则「打开 Stage 即 Full Space」⇒ 真机 logcat 应见
    // SHARED_SPACE；这是容器层迁移生效的硬证据（R1 透视等价性另由截图核对）。
    //
    // WindowContainer 坐标诊断（2026-12-17，R3 修复验证）：内容空间 =
    // 窗口体积（原点 = 体积几何中心，米，+Z 朝用户；界外裁切）。dp→米
    // 的权威换算 = 运行时 PhysicalLengthConverter（官方 guideline 禁止
    // 固定比例），记录 1000 dp 参考值的实际米数 ⇒ 空间密度/裁切预算定量化。
    val lengthConverter = LocalPhysicalLengthConverter.current
    // §1-4 probe panel sizing (user feedback 2026-12-17, corrected reading):
    // StereoImage(SideBySide) presents each half PER-EYE across the whole
    // panel (left eye ← left half, right eye ← right half), so the panel must
    // carry the SINGLE-TILE aspect (= the frame opening, renderer.
    // displayW×displayH metres; 9:16-vertical for this project's 960×1707
    // tiles) — a 2×-wide panel stretched every per-eye view 2× horizontally
    // ("变形"). metres→dp via the runtime PhysicalLengthConverter density
    // (dpToLength(1000 dp) ⇒ m/dp; authoritative across containers, fallback
    // = the measured 0.8 mm/dp).
    fun metersToDp(m: Double): Double {
        val mPerDp = runCatching {
            lengthConverter.dpToLength(1000.dp, LengthUnit.Meters) / 1000.0
        }.getOrDefault(0.0008)
        return if (mPerDp > 0) m / mPerDp else m / 0.0008
    }
    val probeHalfWdp = metersToDp(renderer.displayW.toDouble())
    val probeHalfHdp = metersToDp(renderer.displayH.toDouble())
    LaunchedEffect(Unit) {
        val state = runCatching { context.getSelfSpaceState() }
            .getOrElse { android.util.Log.w("QuiltFrame", "getSelfSpaceState failed: ${it.message}"); null }
        android.util.Log.i("QuiltFrame", "space state = $state (expect SHARED_SPACE under WindowContainer)")
        // 1000 dp reference ⇒ the spatial density in m/dp (measured
        // 2026-12-17: 960 dp ≈ 0.768 m ⇒ 0.8 mm/dp; authoritative source =
        // the runtime converter, not a fixed ratio).
        val refMeters = runCatching { lengthConverter.dpToLength(1000.dp, LengthUnit.Meters) }
            .onFailure { android.util.Log.w("QuiltFrame", "dpToLength failed: ${it.message}") }
            .getOrNull()
        android.util.Log.i(
            "QuiltFrame",
            "spatial density 1000dp ≈ " +
                String.format("%.3f", refMeters ?: Float.NaN) + " m (runtime PhysicalLengthConverter)",
        )
    }
    // head movement recalls the chrome from its idle fade
    LaunchedEffect(hmdTrackingData) {
        val q = hmdTrackingData.hmdPose.rotation
        val prev = lastQuat
        lastQuat = q
        val moved = kotlin.math.abs(q.x - prev.x) + kotlin.math.abs(q.y - prev.y) +
            kotlin.math.abs(q.z - prev.z) + kotlin.math.abs(q.w - prev.w)
        if (moved > 0.002f) poke()
    }
    LaunchedEffect(Unit) {
        while (true) {
            val idle = System.currentTimeMillis() - lastPokeAt > 6000 &&
                !panelOpen && !settingsOpen
            val target = if (idle) 0.15f else 1f
            chromeAlpha = when {
                chromeAlpha > target -> (chromeAlpha - 0.05f).coerceAtLeast(target)
                chromeAlpha < target -> (chromeAlpha + 0.05f).coerceAtMost(target)
                else -> target
            }
            delay(60)
        }
    }

    // ── HUD text (caption throttled to 4 Hz; debug string only in dev mode) ──
    var hudCaption by remember { mutableStateOf(renderer.hudCaption()) }
    var hudDebug by remember { mutableStateOf(renderer.hudText()) }
    LaunchedEffect(debugHud) {
        while (true) {
            hudCaption = renderer.hudCaption()
            if (debugHud) hudDebug = renderer.hudText()
            delay(if (debugHud) 125 else 250)
        }
    }

    // ── attach received quilt (M1.3: region decoder, no whole-image decode) ──
    // NOTE: the Spatial SDK requires texture/material creation on the Android
    // main thread (IllegalStateException otherwise — caught on the emulator),
    // so attachQuiltAssets runs on Main. Since M1.3 the quilt is region-decoded
    // per tile (~6.5 MB max), so the old whole-image decode hitch is gone.
    LaunchedEffect(quiltState.file, quiltState.manifest) {
        val file = quiltState.file
        val manifest = quiltState.manifest
        if (file != null && manifest != null) {
            // M1.3 variant wiring (user constraint ②): stitch direction from
            // the registry (assets/quilt-variants.json) → M0.1 flips, applied
            // BEFORE the crop textures are built (renderer.flips feeds
            // ParallaxCore.viewNumberToRaster via ensureTileTexture/blendAt).
            renderer.flips = QuiltController.flipsFor(manifest.name)
            // decode off the main thread (bitmap decode is pure CPU work)
            runCatching { withContext(Dispatchers.IO) { renderer.prepareQuilt(file, manifest) } }
                .onFailure { android.util.Log.e("QuiltFrame", "prepareQuilt failed", it) }
            // Switch-speedup §1-3 (attach prefetch / no white flash): warm the
            // two centre blend cells BEFORE the geometry rebuild, so the first
            // textured frame is immediate — the old flow left the opening
            // untextured (white) ~300-600 ms while the worker decoded. The
            // warmed tiles are carried across the rebuild (renderer.
            // attachQuiltAssets); on timeout the attach proceeds anyway and
            // the per-frame ensureTileTexture path fills in.
            val tWarm0 = System.currentTimeMillis()
            val warmed = withContext(Dispatchers.IO) {
                runCatching { renderer.warmCenterTiles(WARM_CENTER_TIMEOUT_MS) }.getOrDefault(false)
            }
            android.util.Log.i(
                "QuiltFrame",
                "warm centre tiles=${if (warmed) "ok" else "timeout"} in ${System.currentTimeMillis() - tWarm0}ms",
            )
            // SDK texture/material creation must stay on the main thread
            withContext(Dispatchers.Main) {
                runCatching { renderer.attachQuiltAssets() }
                    .onFailure { android.util.Log.e("QuiltFrame", "attachQuiltAssets failed", it) }
            }
        }
    }

    // ── M1.3 link: album probe on stage entry + watchdog ─────────────────────
    LaunchedEffect(Unit) {
        QuiltController.startWatchdog()
        // Switch-speedup §1-6 wiring: neighbour prefetch (successor's centre
        // tiles, budget-gated) + the memory-pressure degrade ladder hook
        // (RESET ⇒ renderer drops all decoded state and restarts current).
        QuiltController.neighborPrefetchHook = { name -> renderer.prefetchNeighborQuilt(name) }
        QuiltController.onDegradeHook = { d ->
            if (d == QuiltMemoryPolicy.Degrade.RESET) renderer.hardResetToCurrentQuilt()
        }
        // M1.3 fix: re-attach the last quilt from the local cache BEFORE waiting
        // for a selection — an emulator/app restart used to leave a blank
        // opening (nothing was ever re-attached from files/quilts/).
        runCatching { QuiltController.restoreLast() }
        while (true) {
            val ok = withContext(Dispatchers.IO) {
                runCatching { QuiltController.requestAlbumNow() }.isSuccess
            }
            if (ok) break
            delay(3000)
        }
    }

    // refresh the album list whenever the panel opens (live sender LIST) +
    // warm the row-thumbnail cache (design pass §3.3-3)
    LaunchedEffect(panelOpen, albumState.items) {
        if (panelOpen) {
            withContext(Dispatchers.IO) {
                runCatching { QuiltController.requestAlbumNow() }
            }
            QuiltThumbnails.ensure(albumState.items)
        }
    }

    // Switch-speedup §1-6 L0: keep the memory policy's album reference layer
    // in sync with the sender LIST — name + byte length + cache-path refs
    // ONLY (never decoded data; the user's memory-window constraint).
    LaunchedEffect(albumState.items) {
        QuiltController.memoryPolicy.setAlbum(
            albumState.items.map {
                QuiltMemoryPolicy.QuiltRef(
                    name = it.name,
                    byteLength = it.byteLength,
                    path = "files/quilts/${it.name}",
                )
            },
        )
    }

    // ── design pass P0-6: brief accent ✓ once a receive verifies ────────────
    var justReceived by remember { mutableStateOf(false) }
    var prevPhase by remember { mutableStateOf(QuiltController.Phase.IDLE) }
    LaunchedEffect(quiltState.phase) {
        val was = prevPhase
        prevPhase = quiltState.phase
        if (
            quiltState.phase == QuiltController.Phase.VERIFIED &&
            (was == QuiltController.Phase.CONNECTING || was == QuiltController.Phase.RECEIVING)
        ) {
            justReceived = true
            delay(2500)
            justReceived = false
        }
    }
    val syncing = quiltState.phase == QuiltController.Phase.CONNECTING ||
        quiltState.phase == QuiltController.Phase.RECEIVING
    val offline = quiltState.phase == QuiltController.Phase.ERROR
    // Switch-speedup §1-5: queued name (last-tap-wins) + the REAL transfer
    // fraction for the progress ring (received bytes / manifest total).
    val pendingName by QuiltController.pending.collectAsState()
    val transferTotal = quiltState.manifest?.byteLength ?: 0L
    val transferFraction =
        if (transferTotal > 0) quiltState.receivedBytes.toFloat() / transferTotal else 0f

    SpatialView(
        modifier = Modifier.pointerInput(Unit) {
            // M1.3 frame tap → toggle the album dropdown. Targeted at
            // the invisible collider entity named "quilt-tap" (renderer), so
            // taps on the 2D HUD/album panels never trigger it.
            detectTapGestures(
                context = context,
                targetedToEntity = TargetEntity.any { it.getName() == "quilt-tap" },
            ) {
                android.util.Log.i("QuiltFrame", "frame tap detected → panelOpen=${!panelOpen}")
                poke()
                panelOpen = !panelOpen
            }
        },
        update = { _, _ ->
            val pose = hmdTrackingData.hmdPose
            val q = pose.rotation
            renderer.applyHeadPose(
                q.x.toDouble(), q.y.toDouble(), q.z.toDouble(), q.w.toDouble(),
            )
        },
        attachments = {
            // ── HUD: minimal caption (design P0-5); full debug string only in
            // dev mode. Hidden while the dropdown owns the area. ─────────────
            AttachmentPanel(id = "hud") {
                if (!panelOpen && quiltState.manifest != null) {
                    Column(
                        modifier = Modifier
                            .size(440.dp, if (debugHud) 132.dp else 48.dp)
                            .clip(RoundedCornerShape(QuiltTokens.card))
                            .backgroundMaterial(true, Material.Regular)
                            .border(1.dp, QuiltTokens.stroke, RoundedCornerShape(QuiltTokens.card))
                            .graphicsLayer { alpha = chromeAlpha },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = QuiltTokens.s8, vertical = QuiltTokens.s4),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (debugHud) hudDebug else hudCaption,
                                color = PicoTheme.colorScheme.labelPrimary,
                                style = PicoTheme.typography.bodyMedium.copy(
                                    fontSize = if (debugHud) 16.sp else QuiltTokens.caption.sp,
                                ),
                                maxLines = if (debugHud) 2 else 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconPressable(
                                tint = PicoTheme.colorScheme.labelPrimary,
                                onClick = { poke(); settingsOpen = !settingsOpen },
                                size = 40.dp,
                            ) {
                                IconMore(size = 20.dp, color = labelSecondary())
                            }
                        }
                    }
                }
            }
            // ── album dropdown under the transport bar (design §3.3) ────────
            AttachmentPanel(id = "album") {
                if (panelOpen) {
                    val scrollState = rememberScrollState()
                    val scope = rememberCoroutineScope()
                    val items = albumState.items
                    val currentIndex = items.indexOfFirst { it.name == quiltState.manifest?.name }
                    var dropAnim by remember { mutableStateOf(0f) }
                    LaunchedEffect(panelOpen) {
                        if (panelOpen) {
                            for (i in 1..10) {
                                dropAnim = i / 10f
                                delay(20)
                            }
                        } else {
                            dropAnim = 0f
                        }
                    }
                    // open on the current item (design §3.3-7): pin it to the
                    // top of the list so its name/chip/✓ are never half-cut
                    LaunchedEffect(panelOpen, items.size, currentIndex) {
                        if (panelOpen && currentIndex >= 0) {
                            delay(80)
                            scrollState.scrollTo(
                                (currentIndex * 65).coerceIn(0, scrollState.maxValue),
                            )
                        }
                    }
                    Column(
                        modifier = Modifier
                            // Unified width with the transport bar and the
                            // frame opening; hangs right under the bar so the
                            // bottom stays inside the viewport at pitch 0.
                            .size(440.dp, 320.dp)
                            .clip(RoundedCornerShape(QuiltTokens.card))
                            .backgroundMaterial(true, Material.Regular)
                            .border(1.dp, QuiltTokens.stroke, RoundedCornerShape(QuiltTokens.card))
                            .graphicsLayer {
                                alpha = dropAnim
                                translationY = (1f - dropAnim) * (-8.dp.toPx())
                            },
                    ) {
                        // header: title + xmark icon button (no "✕ close" row)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .padding(start = QuiltTokens.s16, end = QuiltTokens.s4),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Quilts",
                                color = PicoTheme.colorScheme.labelPrimary,
                                style = PicoTheme.typography.bodyMedium.copy(
                                    fontSize = QuiltTokens.title.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            IconPressable(
                                tint = PicoTheme.colorScheme.labelPrimary,
                                onClick = { poke(); panelOpen = false },
                            ) {
                                IconXMark()
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(QuiltTokens.line),
                        )
                        val err = albumState.error
                        val listHeight = 231.dp
                        when {
                            albumState.loading && items.isEmpty() -> {
                                Column(
                                    Modifier.fillMaxWidth().height(listHeight),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Spinner(size = 28.dp)
                                    Spacer(Modifier.height(QuiltTokens.s8))
                                    Text(
                                        "Loading album…",
                                        color = labelSecondary(),
                                        style = PicoTheme.typography.bodyMedium.copy(fontSize = 18.sp),
                                    )
                                }
                            }
                            err != null && items.isEmpty() -> {
                                Column(
                                    Modifier.fillMaxWidth().height(listHeight).padding(QuiltTokens.s16),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    IconWarning(size = 28.dp)
                                    Spacer(Modifier.height(QuiltTokens.s8))
                                    Text(
                                        "sender unreachable: $err",
                                        color = labelSecondary(),
                                        style = PicoTheme.typography.bodyMedium.copy(fontSize = 16.sp),
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(QuiltTokens.s8))
                                    PressableBox(
                                        onClick = {
                                            scope.launch(Dispatchers.IO) {
                                                runCatching { QuiltController.requestAlbumNow() }
                                            }
                                        },
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(QuiltTokens.accentSoft)
                                            .padding(horizontal = QuiltTokens.s16, vertical = QuiltTokens.s8),
                                        shape = RoundedCornerShape(999.dp),
                                    ) {
                                        Text(
                                            "Retry",
                                            color = QuiltTokens.accent,
                                            style = PicoTheme.typography.bodyMedium.copy(fontSize = 16.sp),
                                        )
                                    }
                                }
                            }
                            items.isEmpty() -> {
                                Column(
                                    Modifier.fillMaxWidth().height(listHeight),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    IconImagePlaceholder(size = 32.dp)
                                    Spacer(Modifier.height(QuiltTokens.s8))
                                    Text(
                                        "no album entries — is quilt-sender running?",
                                        color = labelSecondary(),
                                        style = PicoTheme.typography.bodyMedium.copy(fontSize = 16.sp),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = QuiltTokens.s16),
                                    )
                                }
                            }
                            else -> {
                                Row(Modifier.fillMaxWidth().height(listHeight)) {
                                    // scrollable list: fixed height (weight()
                                    // misbehaves inside the attachment panel)
                                    Column(
                                        Modifier
                                            .weight(1f)
                                            .height(listHeight)
                                            .verticalScroll(scrollState),
                                    ) {
                                        items.forEachIndexed { index, item ->
                                            val current = item.name == quiltState.manifest?.name
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(64.dp)
                                                    .background(
                                                        if (current) QuiltTokens.accentSoft
                                                        else androidx.compose.ui.graphics.Color.Transparent,
                                                    )
                                                    .clickable {
                                                        poke()
                                                        QuiltController.startReceive(item.name)
                                                        panelOpen = false
                                                    }
                                                    .padding(horizontal = QuiltTokens.s16),
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    RowThumbnail(item.name)
                                                    Spacer(Modifier.width(QuiltTokens.s8 + 2.dp))
                                                    Column(Modifier.weight(1f)) {
                                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                                            Text(
                                                                text = displayQuiltName(item.name),
                                                                color = if (current) QuiltTokens.accent
                                                                else PicoTheme.colorScheme.labelPrimary,
                                                                style = PicoTheme.typography.bodyMedium.copy(
                                                                    fontSize = QuiltTokens.rowName.sp,
                                                                    fontWeight = if (current) FontWeight.Medium
                                                                    else FontWeight.Normal,
                                                                ),
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.weight(1f),
                                                            )
                                                            if (current) {
                                                                Spacer(Modifier.width(QuiltTokens.s4))
                                                                IconCheck(
                                                                    size = 18.dp,
                                                                    color = QuiltTokens.accent,
                                                                )
                                                            }
                                                            Spacer(Modifier.width(QuiltTokens.s4))
                                                            VariantChip(QuiltController.variants[item.name])
                                                        }
                                                        Text(
                                                            text = "${item.cols}×${item.rows} · " +
                                                                "${item.tileWidth}×${item.tileHeight} · " +
                                                                "${item.byteLength / (1024 * 1024)} MB",
                                                            color = labelSecondary(),
                                                            style = PicoTheme.typography.bodyMedium.copy(
                                                                fontSize = QuiltTokens.meta.sp,
                                                            ),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                            }
                                            if (index != items.lastIndex) {
                                                Box(
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .height(1.dp)
                                                        .background(QuiltTokens.line),
                                                )
                                            }
                                        }
                                    }
                                    // thin scroll bar (design §3.3-6)
                                    val contentH = items.size * 65f
                                    val visibleFrac = (231f / contentH).coerceIn(0.15f, 1f)
                                    val indH = 231f * visibleFrac
                                    val frac = if (scrollState.maxValue > 0) {
                                        scrollState.value.toFloat() / scrollState.maxValue
                                    } else {
                                        0f
                                    }
                                    Box(
                                        Modifier
                                            .width(6.dp)
                                            .height(listHeight)
                                            .padding(vertical = QuiltTokens.s4),
                                        contentAlignment = Alignment.TopCenter,
                                    ) {
                                        Column {
                                            Spacer(Modifier.height(((231f - indH) * frac).dp))
                                            Box(
                                                Modifier
                                                    .width(3.dp)
                                                    .height(indH.dp)
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(QuiltTokens.line),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        // footer: chevron scroll buttons + page counter
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(QuiltTokens.hit)
                                .padding(horizontal = QuiltTokens.s8),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconPressable(
                                tint = PicoTheme.colorScheme.labelPrimary,
                                enabled = scrollState.value > 0,
                                onClick = {
                                    scope.launch {
                                        scrollState.scrollTo((scrollState.value - 195).coerceAtLeast(0))
                                    }
                                },
                            ) {
                                IconChevronUp(color = labelSecondary())
                            }
                            Spacer(Modifier.weight(1f))
                            val first = (scrollState.value / 65).toInt() + 1
                            val last = (first + 231 / 65).coerceAtMost(items.size)
                            Text(
                                text = if (items.isEmpty()) "0 of 0" else "$first–$last of ${items.size}",
                                color = labelSecondary(),
                                style = PicoTheme.typography.bodyMedium.copy(fontSize = 16.sp),
                            )
                            Spacer(Modifier.weight(1f))
                            IconPressable(
                                tint = PicoTheme.colorScheme.labelPrimary,
                                enabled = scrollState.value < scrollState.maxValue,
                                onClick = {
                                    scope.launch {
                                        scrollState.scrollTo(
                                            (scrollState.value + 195).coerceIn(0, scrollState.maxValue),
                                        )
                                    }
                                },
                            ) {
                                IconChevronDown(color = labelSecondary())
                            }
                        }
                    }
                }
            }
            // ── transport bar (design §3.1): ◁ name ▾ ▷ shuffle (…) ─────────
            AttachmentPanel(id = "transport") {
                val items = albumState.items
                val currentName = quiltState.manifest?.name
                Row(
                    modifier = Modifier
                        .size(440.dp, 72.dp)
                        .clip(RoundedCornerShape(QuiltTokens.card))
                        .backgroundMaterial(true, Material.Regular)
                        .border(1.dp, QuiltTokens.stroke, RoundedCornerShape(QuiltTokens.card))
                        .graphicsLayer { alpha = chromeAlpha },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconPressable(
                        tint = PicoTheme.colorScheme.labelPrimary,
                        enabled = items.isNotEmpty() && !syncing,
                        onClick = { poke(); QuiltController.step(-1) },
                    ) {
                        IconChevronLeft(
                            color = if (offline) QuiltTokens.amberFg else PicoTheme.colorScheme.labelPrimary,
                        )
                    }
                    Spacer(Modifier.width(QuiltTokens.s8))
                    // name = menu button (pill hit area ≥44 dp); indicator in a
                    // fixed slot so ellipsis eats text, never the glyph
                    PressableBox(
                        onClick = {
                            poke()
                            if (offline) {
                                QuiltController.startReceive(QuiltController.lastRequestedName)
                            } else {
                                android.util.Log.i("QuiltFrame", "name dropdown tap → panelOpen=${!panelOpen}")
                                panelOpen = !panelOpen
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = when {
                                    offline -> "sender offline · retry"
                                    currentName != null -> displayQuiltName(currentName)
                                    else -> "— no quilt —"
                                },
                                color = if (offline) QuiltTokens.amberFg
                                else PicoTheme.colorScheme.labelPrimary,
                                style = PicoTheme.typography.bodyMedium.copy(
                                    fontSize = QuiltTokens.name.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                Modifier.size(20.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                when {
                                    // Switch-speedup §1-5 three-state transfer
                                    // feedback: queued (last-tap-wins) / real
                                    // percentage ring / ✓ done (design §3.1-4:
                                    // accent = active state only).
                                    syncing && pendingName != null ->
                                        IconQueue(size = 16.dp, color = labelSecondary())
                                    syncing -> ProgressRing(fraction = transferFraction, size = 18.dp)
                                    justReceived -> IconCheck(size = 18.dp, color = QuiltTokens.accent)
                                    offline -> IconWarning(size = 16.dp)
                                    panelOpen -> IconChevronUp(size = 16.dp, color = labelSecondary())
                                    else -> IconChevronDown(size = 16.dp, color = labelSecondary())
                                }
                            }
                        }
                    }
                    Spacer(Modifier.width(QuiltTokens.s8))
                    // D1 dual-mode toggle (HMD_EYE_DESIGN §2, user 2026-12-17):
                    // open the immersive Stage (Full Space) for HMD + eye
                    // tracking. Placed near the name/playlist pill.
                    IconPressable(
                        tint = PicoTheme.colorScheme.labelPrimary,
                        onClick = {
                            poke()
                            coroutineScope.launch {
                                val r = spatialNavigator.openStage(
                                    id = IMMERSIVE_STAGE_ID,
                                    style = StageStyle.Mixed,
                                )
                                android.util.Log.i(
                                    "QuiltFrame",
                                    "openStage($IMMERSIVE_STAGE_ID, Mixed) result=$r",
                                )
                            }
                        },
                        size = 40.dp,
                    ) {
                        IconFullspace(size = 20.dp, color = labelSecondary())
                    }
                    Spacer(Modifier.width(QuiltTokens.s8))
                    IconPressable(
                        tint = PicoTheme.colorScheme.labelPrimary,
                        enabled = items.isNotEmpty() && !syncing,
                        onClick = { poke(); QuiltController.step(1) },
                    ) {
                        IconChevronRight(
                            color = if (offline) QuiltTokens.amberFg else PicoTheme.colorScheme.labelPrimary,
                        )
                    }
                    Spacer(Modifier.width(QuiltTokens.s8))
                    // shuffle: accent only when active (design §3.1-1)
                    PressableBox(
                        onClick = { poke(); QuiltController.togglePlayMode() },
                        modifier = Modifier.size(QuiltTokens.hit),
                    ) {
                        Box(
                            Modifier
                                .size(32.dp)
                                .then(
                                    if (playMode == QuiltController.PlayMode.SHUFFLE) {
                                        Modifier.background(QuiltTokens.accentSoft, CircleShape)
                                    } else {
                                        Modifier
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            IconShuffle(
                                size = 22.dp,
                                color = if (playMode == QuiltController.PlayMode.SHUFFLE) QuiltTokens.accent
                                else labelSecondary(0.6f),
                            )
                        }
                    }
                    Spacer(Modifier.width(QuiltTokens.s4))
                    IconPressable(
                        tint = PicoTheme.colorScheme.labelPrimary,
                        onClick = { poke(); settingsOpen = !settingsOpen },
                    ) {
                        Box {
                            IconMore()
                            if (autoPlay) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(QuiltTokens.accent),
                                )
                            }
                        }
                    }
                }
            }
            // ── (…) settings: auto-play + interval + dev-mode debug (P1-10) ──
            AttachmentPanel(id = "settings") {
                if (settingsOpen) {
                    Column(
                        modifier = Modifier
                            .size(280.dp, 200.dp)
                            .clip(RoundedCornerShape(QuiltTokens.card))
                            .backgroundMaterial(true, Material.Regular)
                            .border(1.dp, QuiltTokens.stroke, RoundedCornerShape(QuiltTokens.card)),
                    ) {
                        Text(
                            text = "Frame settings",
                            color = PicoTheme.colorScheme.labelPrimary,
                            style = PicoTheme.typography.bodyMedium.copy(
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            modifier = Modifier.padding(
                                start = QuiltTokens.s16,
                                top = QuiltTokens.s16,
                            ),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = QuiltTokens.s8, vertical = QuiltTokens.s4),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconPressable(
                                tint = if (autoPlay) QuiltTokens.accent else PicoTheme.colorScheme.labelPrimary,
                                onClick = { poke(); QuiltController.toggleAutoPlay() },
                                size = 40.dp,
                            ) {
                                if (autoPlay) IconPause(size = 20.dp, color = QuiltTokens.accent)
                                else IconPlay(size = 20.dp, color = PicoTheme.colorScheme.labelPrimary)
                            }
                            Spacer(Modifier.width(QuiltTokens.s8))
                            Text(
                                text = if (autoPlay) "Auto-play on" else "Auto-play off",
                                color = PicoTheme.colorScheme.labelPrimary,
                                style = PicoTheme.typography.bodyMedium.copy(fontSize = 16.sp),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = QuiltTokens.s16),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Interval",
                                color = labelSecondary(),
                                style = PicoTheme.typography.bodyMedium.copy(fontSize = 16.sp),
                                modifier = Modifier.weight(1f),
                            )
                            listOf(10L, 20L, 30L, 60L).forEach { secs ->
                                val active = intervalMs == secs * 1000
                                PressableBox(
                                    onClick = { poke(); QuiltController.setCarouselInterval(secs * 1000) },
                                    modifier = Modifier
                                        .padding(horizontal = 2.dp)
                                        .clip(RoundedCornerShape(QuiltTokens.chip))
                                        .background(
                                            if (active) QuiltTokens.accentSoft
                                            else androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.06f),
                                        )
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(QuiltTokens.chip),
                                ) {
                                    Text(
                                        text = "${secs}s",
                                        color = if (active) QuiltTokens.accent else labelSecondary(),
                                        style = PicoTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                    )
                                }
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = QuiltTokens.s8)
                                .height(1.dp)
                                .background(QuiltTokens.line),
                        )
                        PressableBox(
                            onClick = { poke(); debugHud = !debugHud },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = QuiltTokens.s16, vertical = QuiltTokens.s8),
                            shape = androidx.compose.ui.graphics.RectangleShape,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "Debug HUD",
                                    color = PicoTheme.colorScheme.labelPrimary,
                                    style = PicoTheme.typography.bodyMedium.copy(fontSize = 16.sp),
                                    modifier = Modifier.weight(1f),
                                )
                                if (debugHud) {
                                    IconCheck(size = 18.dp, color = QuiltTokens.accent)
                                }
                            }
                        }
                    }
                }
            }

            // ── S1 双目探针面板（marker 门控，见 stereoProbe）─────────────────
            // ⚠️ PROTECTED — 双目视差链路的一部分（用户确认在用）：勿删此面板。
            // 旧注释「判定后删」已作废——双目视差是产品功能，不是待判定丢弃的
            // 一次性探针。
            // 400×356 dp = SideBySide 原生宽高比（两格横排 ≈ 1.125:1 @ 7×8
            // 0.5625 单格比），不做拉伸变形。
            AttachmentPanel(id = "stereo") {
                val bmp = stereoBitmap
                if (stereoProbe.isNotEmpty() && bmp != null) {
                    StereoImage(
                        bmp,
                        TextureLayout.SideBySide,
                        Modifier.size(probeHalfWdp.dp, probeHalfHdp.dp),
                    )
                }
            }
        },
    ) { content, attachments ->
        renderer.buildStatic { entity -> content.addEntity(entity) }

        // HUD panel: below the frame. WindowContainer content space: origin
        // = window volume centre (see QuiltFrameRenderer CONTENT ANCHOR) —
        // the stage-era (0, 0.78, −1.2) was clipped outside the volume;
        // delta (0, −1.4, +1.2) keeps the rig's relative geometry.
        val hudAttachment = attachments.entity(id = "hud")
        hudAttachment?.apply {
            components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(0f, -0.62f, 0f))
            }
            content.addEntity(this)
        }

        // Transport bar: mounted on the frame's bottom edge (M1.3+);
        // frame bottom ≈ −0.41 m (0.72 m display + border, centred),
        // bar centre −0.46 m just below it.
        val transportAttachment = attachments.entity(id = "transport")
        transportAttachment?.apply {
            components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(0f, -0.46f, 0.01f))
            }
            content.addEntity(this)
        }

        // Album dropdown: hangs under the transport bar (name ▾); the HUD is
        // hidden while it is open (its area is used by the dropdown).
        // AttachmentPanel anchors by CENTER (design pass verification): the
        // 320 dp panel is ~0.23 m half-height, so centre −0.61 m puts its top
        // (~−0.495) just under the bar bottom (~−0.496) and its bottom
        // (~−0.725) inside the window volume (clipping budget: runtime
        // "window defaultsize 960dp ≈ X m" log).
        val albumAttachment = attachments.entity(id = "album")
        albumAttachment?.apply {
            components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(0f, -0.61f, 0.01f))
            }
            content.addEntity(this)
        }

        // Settings sheet: right of the transport bar
        val settingsAttachment = attachments.entity(id = "settings")
        settingsAttachment?.apply {
            components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(0.28f, -0.60f, 0.01f))
            }
            content.addEntity(this)
        }

        // S1 双目探针（user 2026-12-17 修正语义）：贴在相框开口 = 「相框照片纸」
        // 位置（开口平面前 0.03 m），单格宽高比、与开口同尺寸 ⇒ 双目视差光栅
        // 覆盖替换贴在相框上的贴图（探针阶段用不透明 overlay 演示；产品集成 =
        // 开口材质 per-eye 化，下一相）。相框平面 = 已知深度参照。
        // ⚠️ PROTECTED — 双目视差定位段（勿删/勿移，见 StereoProbe.kt banner）。
        val stereoAttachment = attachments.entity(id = "stereo")
        stereoAttachment?.apply {
            components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(0f, 0f, 0.03f))
            }
            content.addEntity(this)
        }
    }
}

/**
 * Human-readable quilt name for the selection panel (naming optimization,
 * user 2026-12-16): strips the `_qs<C>x<R>a<A>[.ext]` grid suffix (the grid /
 * tile / size facts are shown as row metadata instead) and truncates very
 * long stems around the middle so every row fits one line.
 */
internal fun displayQuiltName(raw: String): String {
    val ext = if (raw.endsWith(".png", ignoreCase = true)) "png" else "jpg"
    val stem = raw.replace(Regex("_qs[0-9]+x[0-9]+a[0-9.]+(\\.[A-Za-z0-9]+)?$"), "")
    val trimmed = if (stem.length > 34) stem.take(18) + "…" + stem.takeLast(12) else stem
    return "$trimmed.$ext"
}

/**
 * Switch-speedup §1-3: cap on how long the attach flow waits for the two
 * centre-tile warm decodes before proceeding anyway (960-tier decode is
 * ~100-300 ms/tile on the single worker ⇒ ~200-600 ms for two typical; the
 * cap bounds the worst case so a slow disk never blocks a switch).
 */
private const val WARM_CENTER_TIMEOUT_MS = 1200L
