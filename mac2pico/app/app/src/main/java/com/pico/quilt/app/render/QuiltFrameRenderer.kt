package com.pico.quilt.app.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.quilt.app.core.ParallaxCore
import com.pico.quilt.app.core.QuiltMemoryPolicy
import com.pico.quilt.app.net.QuiltManifest
import com.pico.quilt.app.net.QuiltController
import kotlinx.coroutines.delay
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * QuiltFrameRenderer — the M1.2 fully-virtual Stage picture frame.
 *
 * Scene graph (all units metres):
 *   root            at the WindowContainer content-space origin (0,0,0) —
 *                   faces +Z (viewer); see the CONTENT ANCHOR note below
 *   └─ rollPivot    rotates about local Z by rollDeg (in-plane, hung-picture)
 *      ├─ backing   opaque black quad (additive-blend base, M0's black canvas)
 *      ├─ quadA     createPlane + per-view CROPPED texture of cell i0,
 *      │             OpacityControllerComponent(1−fu)  (front, z=+0.001)
 *      ├─ quadB     createPlane + per-view CROPPED texture of cell i1
 *      │             (opaque, z=0)
 *      └─ border×4  dark-wood box stand-in (replaced by frame.glb in M2.2)
 *
 * Blending replicates M0's `lighter` weighted average: over a black base,
 * the engine's documented opacity path (OpacityControllerComponent puts the
 * front quad in the semi-transparent pass, far-to-near) gives
 *   pixel = (1−fu)·c(i0) + fu·c(i1)
 * (bisect-9 on the emulator proved both quads composite correctly).
 *
 * Tile mechanism (M1.2 bisect conclusion): the emulator's RawMesh UV0 path
 * sampled unpredictable texture regions (probe quilt: view 0 showed the
 * top-right quadrant, markers flipped; view 3 differed again), and the SDK
 * docs state no UV origin convention. Tiles are therefore CROPS of the
 * received quilt uploaded as per-view TextureResources onto engine-native
 * createPlane quads (UV 0..1, no custom UVs). Since M1.3 the crops are
 * REGION-decoded from the received file (BitmapRegionDecoder, PLAN §7-25 —
 * the 960×1707 tier's full image would be ~367 MB decoded). Crop math is
 * deterministic Kotlin (ParallaxCore.viewNumberToRaster, M0.1 semantics
 * incl. flips); [tileCropFlipV] flips each crop vertically if the engine's
 * plane-UV v-origin turns out inverted (single global knob).
 *
 * Head mapping (HeadPoseParallax, M0.1 semantics): yaw-right → n, pitch-up →
 * roll, vertical NEVER moves n (guaranteed by the core layer).
 */
class QuiltFrameRenderer {

    companion object {
        private const val TAG = "QuiltFrame"
        const val DISPLAY_HEIGHT = 0.72f // quilt display height (metres)
        private const val BORDER_THICKNESS = 0.05f
        private const val BORDER_DEPTH = 0.035f

        // CONTENT ANCHOR — WindowContainer placement (Shared Space fix,
        // 2026-12-17; SHARESPACE_DESIGN §3 R3/R4): inside a
        // DefaultWindowContainer the SpatialView content space is the
        // WINDOW volume — right-handed, metres, origin at the container
        // volume's geometric centre, +Z toward the user (official
        // spatial-sdk-guideline coordinates-and-units); content outside
        // the volume is clipped. The Stage-era anchor (0, 1.4, −1.2)
        // (floor-space eye height / frame distance) sat outside the
        // window volume in this mode — above the top face and behind the
        // centre — which clipped the entire frame + all four panels
        // invisible (scene built / quilt attached / POSE running, nothing
        // rendered). The frame is therefore anchored at the volume centre
        // (0,0,0) with no rotation; the OS places the window ~1.75 m
        // ahead at gaze height, so the centred frame hangs naturally at
        // eye height. All panel positions in QuiltFrameStage shift by the
        // same delta (0, −1.4, +1.2) to keep the rig's relative geometry.

        /**
         * Debug knob (audit 2026-12-16, CODE_REVIEW.md B4 — keep documented,
         * do NOT remove): >=0 pins the front-quad controller opacity to a
         * constant (bisect evidence: e.g. 0.5 froze qa at half opacity so the
         * blend path could be checked without head motion); <0 (the shipped
         * value) uses the live blend weight (1−fu). Never ship a value >=0.
         */
        const val DEBUG_FIXED_FU = -1f

        // Switch-speedup §1-6 (2026-12-17): the old COUNT-based cache bounds
        // (TILE_TEX_LRU=6 / TILE_BITMAP_CACHE=8) are REPLACED by byte budgets
        // owned by QuiltMemoryPolicy (DECODED ≈24 MB / TEX ≈40 MB defaults,
        // device-tunable): a count bound is far too coarse across tile tiers
        // (~6.5 MB/tile at 960×1707 ⇒ 39–52 MB; tiny at small tiers). The
        // budgets also gate the neighbour prefetch and the degrade ladder.
    }

    /** Head-mapping config (±18° yaw / ±25° pitch / ±3° roll / strength 1). */
    val headCfg = HeadPoseParallax.Config()

    /**
     * M0.1 flips for the current quilt. Set from the variant registry
     * (QuiltController.flipsFor, M1.3; amended 2026-12-17 ruling:
     * canonical→NONE, reversed180→NONE — production-side remedy, never
     * double-correct; colflip→MIRROR_X, topfirst→MIRROR_Y). Changing this
     * invalidates the crop textures — callers must rebuild geometry
     * (attachQuiltAssets) afterwards.
     */
    var flips: ParallaxCore.Flips? = null

    // ── scene nodes ──────────────────────────────────────────────────────────
    private var root: Entity? = null
    private var rollPivot: Entity? = null
    private var backing: Entity? = null
    private var quadA: Entity? = null
    private var quadB: Entity? = null
    private var matA: UnlitMaterial? = null
    private var matB: UnlitMaterial? = null
    /**
     * §2 frame lighting (ACTIVATION §2): the border boxes use a PBR material
     * (wood baseColor + matte roughness + procedural grain normal map for the
     * directional-highlight / anisotropy approximation — the SDK material has
     * no explicit anisotropy parameter). Created lazily once per renderer and
     * CACHED across geometry rebuilds (quilt switches); released in release().
     * quilt + backing stay Unlit (a flat lenticular image must not be lit).
     */
    private var woodMat: PhysicallyBasedMaterial? = null
    private var woodNormalTex: TextureResource? = null
    private var woodRoughTex: TextureResource? = null
    /**
     * Synthetic directional light (fallback when the system/room IBL is not
     * available — Shared Space availability is device-verified; the marker
     * files/frame-light.txt "nolight" disables it for the A/B). Light entity
     * is added in buildStatic.
     */
    var syntheticLightEnabled: Boolean = true
    private var lightEntity: Entity? = null
    private var opA: OpacityControllerComponent? = null
    /**
     * M1.3 memory plan (PLAN §7-25): the 960×1707 tier's full quilt decodes to
     * ~367 MB of pixels (over the 256 MB texture cap and OOM-prone), so tiles
     * are REGION-decoded from the received file instead of cropping one big
     * in-memory Bitmap (~6.5 MB per tile). The decoder holds no pixel cache.
     */
    private var regionDecoder: BitmapRegionDecoder? = null
    private val tileTextures = HashMap<Int, TextureResource>()
    private val texLru = ArrayDeque<Int>()
    private var texAView = -1
    private var texBView = -1
    private val borderEntities = ArrayList<Entity>()

    // ── tile pipeline (M1.3 perf, user report "emulator 有点卡") ─────────────
    // JPEG region-decode of one 960×1707 tile is ~100–300 ms of pure CPU work;
    // running it on the main thread (where M1.2 did it) dropped fps to ~8
    // during head sweeps. The decode now runs on a single worker thread and
    // the resulting bitmap is cached (access-order LRU); the Main thread only
    // does the (few-ms) TextureResource upload, and only for views that are
    // still needed when the decode completes (generation-checked).
    private val tileExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "quilt-tile-decode").apply { isDaemon = true }
    }

    /**
     * view n → decoded tile bitmap (final form incl. tileCropFlipV). Access-
     * order so the iterator head = least-recently-used (eviction order). Byte
     * accounting lives in [QuiltController.memoryPolicy] (switch-speedup §1-6),
     * NOT in a count bound.
     */
    private val decodedTiles = LinkedHashMap<Int, Bitmap>(8, 0.75f, true)

    /** view n → uploaded texture's byte count (byte-budget eviction input). */
    private val texEntryBytes = HashMap<Int, Long>()

    /**
     * L2 neighbour prefetch (switch-speedup §1-6): the successor quilt's two
     * centre tiles, decoded AHEAD of the switch so attaching it skips the
     * centre-tile decode wait. Keyed by quilt NAME — view numbers collide
     * across quilts, so a flat view-keyed cache would be the stale-tile bug
     * class all over again (CODE_REVIEW §7-1). At most ONE quilt is held here
     * (replaced on each new prefetch); bytes count against the decoded budget.
     */
    private val neighborTiles = HashMap<String, MutableMap<Int, Bitmap>>()

    /** View numbers warmed by [warmCenterTiles], carried across the rebuild. */
    private var warmTargets: Set<Int>? = null

    /** The quilt file currently prepared (RESET-degrade restart source). */
    private var currentQuiltFile: File? = null

    /** Views whose decode is in flight (dedup). Guarded by this set. */
    private val tileInFlight = HashSet<Int>()

    /** Bumped on every geometry rebuild; stale decode results are dropped. */
    @Volatile
    private var tileGeneration = 0

    /** M1.3 tap target ("quilt-tap"): invisible collider over the opening. */
    private var tapEntity: Entity? = null
    /** Current frame opening size (metres) — public for probe panel sizing. */
    var displayW = 0.35f
        private set
    var displayH = DISPLAY_HEIGHT
        private set

    // ── live state (read by HUD / verification) ──────────────────────────────
    @Volatile var viewN: Double = Double.NaN
    @Volatile var rollDeg: Double = Double.NaN
    @Volatile var blendI0 = -1
    @Volatile var blendI1 = -1
    @Volatile var blendFu = 0.0
    @Volatile var yawRightDeg = Double.NaN
    @Volatile var pitchUpDeg = Double.NaN

    /**
     * Calibration-corrected head yaw (right positive) in RADIANS — the same
     * dyaw [applyHeadPose] feeds [HeadPoseParallax.fromHeadPose]. NaN until
     * the first pose. Consumed by the per-eye stereo probe (StereoProbe /
     * PerEyeParallax, HMD_EYE_DESIGN §3.5); read-only telemetry, no mapping
     * maths involved.
     */
    val dyawRightRad: Double
        get() = if (yawRightDeg.isNaN()) Double.NaN else Math.toRadians(yawRightDeg)
    @Volatile var fps = 0
    @Volatile var statusText = "waiting for quilt…"
    @Volatile var manifest: QuiltManifest? = null

    private var calib: HeadPoseParallax.Calibration? = null
    private var frameCount = 0
    private var lastFpsAt = 0L
    private var lastPoseLogAt = 0L
    private var pendingQuiltFile: File? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * Calibration knob: flip every tile crop vertically. Shipped false — the
     * M1.2 quadrant probes proved the engine plane UV is upright (PLAN §7-21),
     * so nothing flips today; kept as the single global remedy if a future
     * SDK/emulator change inverts the v-origin (README §5-2).
     */
    var tileCropFlipV: Boolean = false

    /**
     * Build the static scene graph once (SpatialView initial). Quilt content
     * (texture + tile meshes) is attached later via [setQuilt].
     */
    fun buildStatic(addEntity: (Entity) -> Unit) {
        val r = Entity()
        // WindowContainer content space: origin = window volume centre,
        // +Z toward the user ⇒ the frame hangs centred, no rotation.
        r.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3.ZERO)
        }
        root = r

        val pivot = Entity()
        rollPivot = pivot
        r.addChild(pivot)

        // placeholder aspect until a manifest arrives; setQuilt rescales.
        // Single-tile default 0.5625 (matches M0 viewer.js resizeViewport, not the
        // full-grid 0.492 inspector default).
        displayW = DISPLAY_HEIGHT * 0.5625f
        buildFrameGeometry(displayW, displayH)

        addEntity(r)
        Log.i(TAG, "scene built: root at window-content origin (0, 0, 0)")

        // §2 synthetic directional light (fallback room lighting): upper-right,
        // in front of the user, beaming down-forward at the frame. Default
        // light orientation is (0,0,-1); Euler X tilts the beam downward.
        if (syntheticLightEnabled && lightEntity == null) {
            val light = Entity()
            light.setName("frame-light")
            light.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(0.6f, 1.0f, 1.2f))
                setEulerAngles(EulerAngles(-40f, 25f, 0f))
            }
            runCatching {
                light.components.set(
                    DirectionalLightComponent(Color4(1f, 1f, 1f, 1f), 1500f, false),
                )
            }.onFailure {
                Log.w(TAG, "directional light component failed: ${it.message}")
            }
            addEntity(light)
            lightEntity = light
            Log.i(TAG, "frame synthetic directional light added (intensity 1500)")
        }
    }

    /**
     * MAIN thread, lazy once: PBR wood material + procedural grain textures
     * (WoodTextures math is pure; the Bitmap assembly is ~65k px, one-off at
     * first geometry build). Falls back to the old Unlit wood on any resource
     * failure so the frame is never invisible.
     */
    private fun ensureWoodMaterial(): PhysicallyBasedMaterial? {
        woodMat?.let { return it } // cached across geometry rebuilds
        val normalBmp = android.graphics.Bitmap.createBitmap(
            WoodTextures.SIZE, WoodTextures.SIZE, android.graphics.Bitmap.Config.ARGB_8888,
        )
        val roughBmp = android.graphics.Bitmap.createBitmap(
            WoodTextures.SIZE, WoodTextures.SIZE, android.graphics.Bitmap.Config.ARGB_8888,
        )
        val nPix = IntArray(WoodTextures.SIZE * WoodTextures.SIZE)
        val rPix = IntArray(WoodTextures.SIZE * WoodTextures.SIZE)
        val step = 1.0 / WoodTextures.SIZE
        var idx = 0
        for (py in 0 until WoodTextures.SIZE) {
            for (px in 0 until WoodTextures.SIZE) {
                val u = px * step
                val v = py * step
                val n = WoodTextures.normalAt(u, v)
                val rg = WoodTextures.roughnessAt(u, v)
                nPix[idx] = (0xFF shl 24) or
                    ((n[0] * 255).toInt() shl 16) or
                    ((n[1] * 255).toInt() shl 8) or
                    (n[2] * 255).toInt()
                val g = (rg * 255).toInt().coerceIn(0, 255)
                rPix[idx] = (0xFF shl 24) or (g shl 16) or (g shl 8) or g
                idx++
            }
        }
        normalBmp.setPixels(nPix, 0, WoodTextures.SIZE, 0, 0, WoodTextures.SIZE, WoodTextures.SIZE)
        roughBmp.setPixels(rPix, 0, WoodTextures.SIZE, 0, 0, WoodTextures.SIZE, WoodTextures.SIZE)
        val mat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            // wood tone (slightly lifted from the old unlit 0.28/0.20/0.14 —
            // PBR shading darkens; tune on device against the VST room light)
            setBaseColor(Color4(0.34f, 0.25f, 0.17f, 1f))
            setRoughness(0.85f) // matte wood
            setMetallic(0.0f)
            setNormalTexture(
                TextureResource(normalBmp).also { it.toGlobal() }.also { woodNormalTex = it },
            )
            setNormalScale(1.0f)
            setRoughnessTexture(
                TextureResource(roughBmp).also { it.toGlobal() }.also { woodRoughTex = it },
            )
        }.also { it.toGlobal() }
        woodMat = mat
        Log.i(TAG, "frame PBR wood material built (normal+roughness grain textures)")
        return mat
    }

    private fun buildFrameGeometry(w: Float, h: Float) {
        // release previous geometry (quilt switch)
        backing?.destroy(); quadA?.destroy(); quadB?.destroy()
        borderEntities.forEach { it.destroy() }
        borderEntities.clear()
        tapEntity?.destroy(); tapEntity = null
        tileTextures.values.forEach { runCatching { it.close() } }
        tileTextures.clear(); texLru.clear()
        texEntryBytes.clear()
        texAView = -1; texBView = -1
        // invalidate in-flight decodes and drop the previous quilt's bitmaps
        tileGeneration++
        synchronized(tileInFlight) { tileInFlight.clear() }
        synchronized(decodedTiles) { decodedTiles.clear() }
        // Byte-budget accounting resets with the caches (switch-speedup §1-6).
        // NEIGHBOR tiles survive a switch (they belong to the SUCCESSOR), so
        // their bytes are re-admitted after the reset instead of being lost.
        val neighborBytes: Long = synchronized(neighborTiles) {
            neighborTiles.values.sumOf { m -> m.values.sumOf { it.byteCount.toLong() } }
        }
        QuiltController.memoryPolicy.decoded.resetUsage()
        if (neighborBytes > 0) QuiltController.memoryPolicy.decoded.admit(neighborBytes)
        QuiltController.memoryPolicy.tex.resetUsage()
        matA?.let { runCatching { it.close() } }; matA = null
        matB?.let { runCatching { it.close() } }; matB = null

        val pivot = rollPivot ?: return

        // black backing (additive base) — slightly larger than the art area
        val backW = w + 2 * BORDER_THICKNESS
        val backH = h + 2 * BORDER_THICKNESS
        val backMesh = MeshResource.createPlane(width = backW, height = backH, cornerRadius = 0.0f)
            .also { it.toGlobal() }
        // M1.2 bisect finding: materials created inside a coroutine scope and
        // NOT toGlobal()'d get corrupted/released by the engine (colors render
        // as garbage). Recipe now matches the SDK docs example: create() +
        // explicit setters + toGlobal().
        val backMat = UnlitMaterial.create().apply {
            setBlendingMode(BlendingMode.OPAQUE)
            setBaseColor(Color4(0f, 0f, 0f, 1f))
        }.also { it.toGlobal() }
        val back = ModelEntity(backMesh, backMat)
        back.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0f, -0.004f))
        pivot.addChild(back)
        backing = back

        // Blend quads — M1.2 bisect conclusion: two overlapping ADD-blended
        // quads render corrupted on the emulator; the RawMesh tile mesh +
        // texture + OPAQUE/TRANSPARENT + toGlobal() path renders correctly.
        // Blend math is therefore reproduced with plain alpha compositing:
        //   quadA (i0) OPAQUE, opacity 1, z = 0
        //   quadB (i1) TRANSPARENT, opacity = fu, z = +0.001, depth-write off
        //   ⇒ pixel = fu·c(i1) + (1−fu)·c(i0)   (exactly M0's 1-D blend)
        // Each quad owns its plane mesh instance (no shared MeshResource).
        val blankMeshA = MeshResource.createPlane(width = w, height = h, cornerRadius = 0.0f)
            .also { it.toGlobal() }
        val blankMeshB = MeshResource.createPlane(width = w, height = h, cornerRadius = 0.0f)
            .also { it.toGlobal() }
        // Roles (M1.2 bisect, round 3): the OPAQUE quad (i1) sits at z=0 and
        // writes depth (opaque pass); the TRANSPARENT quad (i0) carries
        // alpha = 1−fu, sits in front (z=+0.001) with depth-write off
        // (transparent pass draws after opaque) ⇒
        //   pixel = (1−fu)·c(i0) + fu·c(i1)   over the black backing.
        // The previous arrangement (opaque i0 in front + transparent i1 in
        // front) rendered as pure c(i0): the engine's transparent contribution
        // was lost — role swap + standard opaque→transparent order fixes it.
        // M1.2 blend = official opacity pattern (SDK docs opacity-control +
        // entity-rendering-order): both materials OPAQUE; the FRONT quad (qa,
        // blend cell i0) carries OpacityControllerComponent(1−fu) so the
        // engine puts it in the semi-transparent pass (far-to-near) and
        // alpha-composites it over qb (opaque, cell i1, z=0):
        //   pixel = (1−fu)·c(i0) + fu·c(i1)   — M0's 1-D blend.
        // Bisect 5–9 finding: BlendingMode.TRANSPARENT + setOpacity silently
        // failed on the emulator (transparent contribution lost);
        // OpacityControllerComponent is the documented opacity path and
        // bisect-9 (red qb + blue qa @0.5 → magenta) proved both quads blend.
        matA = UnlitMaterial.create().apply {
            setBlendingMode(BlendingMode.OPAQUE)
            setBaseColor(Color4.WHITE)
        }.also { it.toGlobal() }
        matB = UnlitMaterial.create().apply {
            setBlendingMode(BlendingMode.OPAQUE)
            setBaseColor(Color4.WHITE)
        }.also { it.toGlobal() }
        matB?.setOpacity(1f) // constant; was re-set every frame (perf)
        val qb = ModelEntity(blankMeshB, matB!!)
        qb.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0f, 0f))
        pivot.addChild(qb)
        quadB = qb
        val qa = ModelEntity(blankMeshA, matA!!)
        qa.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0f, 0.001f))
        val opa = OpacityControllerComponent(1f)
        qa.components.set(opa)
        opA = opa
        pivot.addChild(qa)
        quadA = qa

        // border stand-in: 4 dark-wood boxes around the art area.
        // §2 (ACTIVATION §2-1): PBR wood (baseColor + matte roughness + grain
        // normal/roughness textures for the directional-highlight / anisotropy
        // approximation) replaces the unlit flat wood; falls back to the old
        // unlit material if PBR resource creation fails. quilt + backing stay
        // Unlit (a flat lenticular image must not be lit).
        val wood: com.pico.spatial.core.ecs.resource.Material =
            runCatching { ensureWoodMaterial() }.getOrNull() ?: UnlitMaterial.create().apply {
                setBlendingMode(BlendingMode.OPAQUE)
                setBaseColor(Color4(0.28f, 0.20f, 0.14f, 1f))
            }.also { it.toGlobal() }
        val t = BORDER_THICKNESS
        fun addBar(cx: Float, cy: Float, sz: Vector3) {
            val mesh = MeshResource.createBox(size = sz, cornerRadius = 0.004f).also { it.toGlobal() }
            val bar = ModelEntity(mesh, wood)
            bar.components[TransformComponent::class.java]?.setPosition(Vector3(cx, cy, BORDER_DEPTH / 2f))
            pivot.addChild(bar)
            borderEntities.add(bar)
        }
        addBar(0f, h / 2f + t / 2f, Vector3(w + 2 * t, t, BORDER_DEPTH)) // top
        addBar(0f, -h / 2f - t / 2f, Vector3(w + 2 * t, t, BORDER_DEPTH)) // bottom
        addBar(-w / 2f - t / 2f, 0f, Vector3(t, h, BORDER_DEPTH)) // left
        addBar(w / 2f + t / 2f, 0f, Vector3(t, h, BORDER_DEPTH)) // right

        // M1.3 tap target (user constraint ①): invisible collider covering the
        // art opening. The stage's pointerInput runs
        // detectTapGestures(targetedToEntity = TargetEntity.any {
        // it.getName() == "quilt-tap" }) to toggle the quilt-selection panel.
        // No visual mesh: Interaction needs InteractableComponent + collider.
        val tap = Entity()
        tap.setName("quilt-tap")
        tap.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0f, 0.02f))
        tap.components.set(InteractableComponent())
        val tapShape = ShapeResource.createBox(Vector3(w, h, 0.05f)).also { it.toGlobal() }
        val tapPhys = PhysicsMaterialResource().also { it.toGlobal() }
        tap.components.set(
            CollisionComponent(
                collisionShape = listOf(tapShape),
                physicsMaterial = tapPhys,
            ),
        )
        pivot.addChild(tap)
        tapEntity = tap
    }

    /**
     * BACKGROUND thread: open a region decoder on the received quilt (pure CPU
     * work, no SDK calls; M1.3 replaces the whole-image BitmapFactory.decodeFile
     * — PLAN §7-25: the 960×1707 tier would be ~367 MB decoded). Tiles are
     * region-decoded per view in [ensureTileTexture]. [attachQuiltAssets] then
     * runs on the main thread.
     */
    fun prepareQuilt(file: File, manifest: QuiltManifest) {
        this.manifest = manifest
        pendingQuiltFile = file
        currentQuiltFile = file
        val m = manifest
        // Display aspect = the SINGLE-TILE aspect (tileWidth/tileHeight), NOT the
        // full-grid aspect. The frame opening shows ONE view (a single tile blended
        // with its neighbour), so it must match the tile's native aspect or the view
        // is distorted. (2026-12-17 fix: the old full-grid formula — the M0 web
        // demo's resizeInspector aspect, not resizeViewport's — squeezed 7×8 grids
        // by ~14% horizontally. M0 viewer.js resizeViewport uses tileWidth/tileHeight.)
        val quiltAspect = m.tileWidth.toDouble() / m.tileHeight
        displayH = DISPLAY_HEIGHT
        displayW = (DISPLAY_HEIGHT * quiltAspect).toFloat()
        runCatching { regionDecoder?.recycle() }
        val dec = BitmapRegionDecoder.newInstance(file.absolutePath, false)
            ?: error("region decoder failed: ${file.absolutePath}")
        val gw = m.cols * m.tileWidth
        val gh = m.rows * m.tileHeight
        require(dec.width == gw && dec.height == gh) {
            "image ${dec.width}x${dec.height} != grid ${gw}x${gh} (${m.name})"
        }
        regionDecoder = dec
        Log.i(TAG, "quilt region decoder ready: ${m.name} ${dec.width}x${dec.height}")
        // ── ghost fix (2026-12-17 15:1x, user report "鬼影没有解决") ──────────
        // decodedTiles is keyed by VIEW NUMBER only and used to be cleared
        // solely in buildFrameGeometry (which runs LATER, in attach). The
        // warm path (warmCenterTiles) then hit the PREVIOUS quilt's stale
        // centre tiles instantly ("ready in 1ms"), attachQuiltAssets carried
        // them across the rebuild, and this quilt's own decode was dropped by
        // the generation bump ⇒ the new frame showed the previous quilt's
        // centre tiles — the ghost chain (same bug class as the stereo
        // stale-cache, CODE_REVIEW §7-1, now in the mono warm path).
        // Fix: invalidate here — BEFORE warm/prefetch can mistake old tiles
        // for new ones — so warmCenterTiles' readiness poll waits for THIS
        // quilt's real decodes, and in-flight previous-quilt decodes are
        // dropped by the generation bump.
        tileGeneration++
        synchronized(tileInFlight) { tileInFlight.clear() }
        synchronized(decodedTiles) {
            decodedTiles.clear()
            // Consume THIS quilt's neighbour prefetch (decoded while it was
            // the "next"): its centre tiles land straight in the working set.
            // Byte accounting: resetUsage() wipes everything, then re-admit
            // the neighbour bytes that survive (consumed + other entries).
            val consumed = synchronized(neighborTiles) { neighborTiles.remove(m.name) }
            val otherNeighborBytes = synchronized(neighborTiles) {
                neighborTiles.values.sumOf { mm -> mm.values.sumOf { it.byteCount.toLong() } }
            }
            QuiltController.memoryPolicy.decoded.resetUsage()
            var admit = otherNeighborBytes
            if (consumed != null && consumed.isNotEmpty()) {
                consumed.forEach { (n, bmp) -> decodedTiles[n] = bmp }
                admit += consumed.values.sumOf { it.byteCount.toLong() }
                Log.i(TAG, "neighbour prefetch consumed: ${m.name} views=${consumed.keys}")
            }
            if (admit > 0) QuiltController.memoryPolicy.decoded.admit(admit)
        }
    }

    /** MAIN thread: (re)build frame geometry for the prepared quilt. */
    fun attachQuiltAssets() {
        val m = manifest ?: return
        // Switch-speedup §1-3: carry the tiles warmed by warmCenterTiles()
        // across the geometry rebuild — buildFrameGeometry clears the caches
        // to free the OLD quilt's resources, but the warmed ones BELONG to the
        // new quilt. Re-admitted under the byte budget so the first frame is
        // textured (no white flash window).
        val carried = synchronized(decodedTiles) {
            val t = warmTargets
            warmTargets = null
            if (t == null) emptyMap<Int, Bitmap>() else decodedTiles.filterKeys { it in t }
        }
        buildFrameGeometry(displayW, displayH)
        if (carried.isNotEmpty()) {
            val budget = QuiltController.memoryPolicy.decoded
            synchronized(decodedTiles) {
                carried.forEach { (n, bmp) ->
                    val bytes = bmp.byteCount.toLong()
                    while (budget.evictionNeededFor(bytes) > 0) {
                        val it = decodedTiles.entries.iterator()
                        if (!it.hasNext()) break
                        val eldest = it.next()
                        budget.release(eldest.value.byteCount.toLong())
                        it.remove()
                    }
                    decodedTiles[n] = bmp
                    budget.admit(bytes)
                }
            }
        }
        val flipsStr = when (flips) {
            null -> "canonical"
            ParallaxCore.Flips.BOTH -> "reversed180(BOTH)"
            ParallaxCore.Flips.MIRROR_X -> "colflip(MIRROR_X)"
            ParallaxCore.Flips.MIRROR_Y -> "topfirst(MIRROR_Y)"
            ParallaxCore.Flips.NONE -> "canonical(NONE)"
            else -> "flips($flips)"
        }
        statusText = "M1.3 ${m.name} (${m.cols}x${m.rows}, nMax ${m.nMax}, $flipsStr)"
        Log.i(TAG, "quilt attached: ${m.name} display ${displayW}x${displayH} m flips=$flipsStr")
        // Switch-speedup §1-6 measurement: budget usage + process PSS at every
        // switch (historical reference: TOTAL PSS ≈344 MB @960 tier).
        // Debug.getPss() = native process PSS in KB (the getRuntimeStats()
        // overload returns a String map, NOT a stats object — verified via
        // javap on android-35).
        val pssKb = runCatching { Debug.getPss() }.getOrNull()
        val pol = QuiltController.memoryPolicy
        Log.i(
            TAG,
            "memory: decoded=${pol.decoded.usedBytes / 1024}/${pol.decoded.limitBytes / 1024}KB " +
                "tex=${pol.tex.usedBytes / 1024}/${pol.tex.limitBytes / 1024}KB " +
                "pss≈${(pssKb ?: -1L) / 1024}MB degrade=${pol.degradeLevel} " +
                "window=[${pol.previousName ?: "—"}/${pol.currentName ?: "—"}/${pol.nextName ?: "—"}]",
        )
    }

    /**
     * MAIN thread: TextureResource of view n's tile (M0.1 raster cell via
     * ParallaxCore.viewNumberToRaster). Fast path: a decoded bitmap is already
     * cached → upload now (few ms). Slow path: kick an async region-decode on
     * the tile worker and return null (the caller retries next frame; the
     * decode completion posts back to Main and uploads if the view is still
     * needed). Uploaded textures stay LRU-bounded for VRAM.
     */
    private fun ensureTileTexture(n: Int): TextureResource? {
        tileTextures[n]?.let { return it }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { ensureTileTexture(n) }
            return null
        }
        val cached = synchronized(decodedTiles) { decodedTiles[n] }
        if (cached != null && !cached.isRecycled) {
            return uploadTileTexture(n, cached)
        }
        requestTileDecode(n)
        return null
    }

    /** MAIN thread: upload an already-decoded tile bitmap as a TextureResource. */
    private fun uploadTileTexture(n: Int, bmp: Bitmap): TextureResource? {
        tileTextures[n]?.let { return it }
        val tex = TextureResource(bmp).also { it.toGlobal() }
        // Byte-budget eviction (switch-speedup §1-6): drop oldest TEXTURES
        // until the incoming tile fits the tex budget. Evicted bitmaps are
        // NOT recycled — a TextureResource may still reference their pixels
        // (the old count-based path also only dropped references).
        val budget = QuiltController.memoryPolicy.tex
        val bytes = bmp.byteCount.toLong()
        while (budget.evictionNeededFor(bytes) > 0 && texLru.isNotEmpty()) {
            val old = texLru.removeFirst()
            if (old != n) {
                budget.release(texEntryBytes.remove(old) ?: 0L)
                tileTextures.remove(old)?.let { runCatching { it.close() } }
            }
        }
        tileTextures[n] = tex
        texLru.addLast(n)
        texEntryBytes[n] = bytes
        budget.admit(bytes)
        Log.d(TAG, "tile tex built: view $n")
        return tex
    }

    /**
     * Streaming view changes (user 2026-12-16): enqueue decodes for the blend
     * neighbourhood (i0/i1 ± 1) so a head sweep never waits on a region decode
     * mid-motion — by the time fu crosses into the next cell its texture is
     * already in the bitmap cache (upload on Main is a few ms). Live cells are
     * requested first by the caller, so FIFO order keeps them ahead of the
     * prefetch backlog. No-op for views already decoded/textured/in-flight.
     */
    private fun prefetchNeighborhood(i0: Int, i1: Int) {
        val m = manifest ?: return
        // Degrade ladder (switch-speedup §1-6): NO_PREFETCH/RESET stop all
        // prefetching; SHRUNK keeps it under the halved budgets.
        when (QuiltController.memoryPolicy.degradeLevel) {
            QuiltMemoryPolicy.Degrade.NO_PREFETCH,
            QuiltMemoryPolicy.Degrade.RESET, -> return
            else -> {}
        }
        val last = ParallaxCore.nMax(m.cols, m.rows)
        val candidates = linkedSetOf(i0 - 1, i0 + 1, i1 - 1, i1 + 1)
        for (n in candidates) {
            if (n < 0 || n > last) continue
            if (tileTextures.containsKey(n)) continue
            val cached = synchronized(decodedTiles) { decodedTiles.containsKey(n) }
            if (cached) continue
            requestTileDecode(n)
        }
    }

    /** Any thread: schedule one async region-decode of view n (deduped). */
    private fun requestTileDecode(n: Int) {
        val m = manifest ?: return
        val dec = regionDecoder ?: return
        val gen = tileGeneration
        synchronized(tileInFlight) {
            if (!tileInFlight.add(n)) return
        }
        val vr = ParallaxCore.viewNumberToRaster(n.toDouble(), m.cols, m.rows, flips)
        val rect = Rect(
            vr.rc * m.tileWidth, vr.rr * m.tileHeight,
            (vr.rc + 1) * m.tileWidth, (vr.rr + 1) * m.tileHeight,
        )
        val flipV = tileCropFlipV
        tileExecutor.execute {
            var bmp: Bitmap? = null
            val t0 = System.currentTimeMillis()
            try {
                val opts = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                    inMutable = true
                }
                var cropped = dec.decodeRegion(rect, opts)
                if (cropped == null) {
                    Log.w(TAG, "decodeRegion failed: view $n rect $rect")
                    return@execute
                }
                if (flipV) {
                    val mm = Matrix()
                    mm.postScale(1f, -1f)
                    val flipped = Bitmap.createBitmap(
                        cropped, 0, 0, cropped.width, cropped.height, mm, true,
                    )
                    if (flipped !== cropped) runCatching { cropped.recycle() }
                    cropped = flipped
                }
                bmp = cropped
            } catch (e: Exception) {
                // decoder recycled by a quilt switch mid-decode, or IO error
                Log.w(TAG, "tile decode view $n failed: ${e.message}")
            } finally {
                synchronized(tileInFlight) { tileInFlight.remove(n) }
            }
            val out = bmp ?: return@execute
            val ms = System.currentTimeMillis() - t0
            val dropped = synchronized(decodedTiles) {
                if (gen != tileGeneration) true
                else {
                    admitDecodedTileLocked(n, out)
                    false
                }
            }
            if (dropped) {
                runCatching { out.recycle() }
                return@execute
            }
            Log.d(TAG, "tile decoded: view $n cell (${vr.rc},${vr.rr}) in ${ms}ms")
            mainHandler.post {
                if (gen != tileGeneration) return@post
                // upload only if this view is one of the live blend cells
                if (blendI0 == n || blendI1 == n) uploadTileTexture(n, out)
            }
        }
    }

    /**
     * Byte-budget admission for decodedTiles (caller holds the decodedTiles
     * lock): evict least-recently-used tiles until [bmp] fits the DECODED
     * budget, then insert. Evicted bitmaps are dropped WITHOUT recycle() —
     * an uploaded TextureResource may still reference their pixels (same
     * discipline as the old count-based eviction; GC reclaims).
     */
    private fun admitDecodedTileLocked(n: Int, bmp: Bitmap) {
        val budget = QuiltController.memoryPolicy.decoded
        val bytes = bmp.byteCount.toLong()
        while (budget.evictionNeededFor(bytes) > 0) {
            val it = decodedTiles.entries.iterator()
            if (!it.hasNext()) break
            val eldest = it.next()
            budget.release(eldest.value.byteCount.toLong())
            it.remove()
        }
        decodedTiles[n] = bmp
        budget.admit(bytes)
    }

    /**
     * Switch-speedup §1-3 (attach prefetch / no white flash): decode the two
     * blend cells the opening will show FIRST (current head pose; centre cells
     * when no pose yet) BEFORE [attachQuiltAssets] rebuilds the geometry, so
     * the first textured frame is immediate — the old flow left the opening
     * untextured (white) for ~300-600 ms while the worker decoded. Waits up to
     * [timeoutMs] for both tiles; returns false on timeout (attach proceeds
     * anyway — the per-frame ensureTileTexture path still fills in).
     * IO/background thread (polls the synchronized cache).
     */
    suspend fun warmCenterTiles(timeoutMs: Long): Boolean {
        val m = manifest ?: return false
        val targets = if (blendI0 >= 0 && blendI1 >= 0) {
            setOf(blendI0, blendI1)
        } else {
            val center = ParallaxCore.nMax(m.cols, m.rows) / 2
            val blend = ParallaxCore.blendAt(center.toDouble(), m.cols, m.rows, flips)
            setOf(blend.cells[0].n, blend.cells[1].n)
        }
        warmTargets = targets
        for (n in targets) requestTileDecode(n)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val ready = synchronized(decodedTiles) { targets.all { decodedTiles.containsKey(it) } }
            if (ready) {
                Log.i(TAG, "warm centre tiles ready: $targets")
                return true
            }
            delay(20)
        }
        Log.i(TAG, "warm centre tiles timeout after ${timeoutMs}ms: $targets")
        return false
    }

    /**
     * Switch-speedup §1-6 L2 neighbour prefetch: while the current quilt is
     * displayed, decode the SUCCESSOR's two centre tiles (only when the
     * successor is already on disk AND the byte budget has headroom —
     * [QuiltMemoryPolicy.canPrefetch] — so "neighbours never hold full data"
     * and the memory window both hold). Held in [neighborTiles] keyed by name;
     * consumed by [prepareQuilt] when the successor becomes current. Any
     * thread; one short-lived daemon thread per prefetch.
     */
    fun prefetchNeighborQuilt(name: String) {
        val policy = QuiltController.memoryPolicy
        if (policy.degradeLevel != QuiltMemoryPolicy.Degrade.NORMAL) {
            Log.i(TAG, "neighbor prefetch skipped (degrade=${policy.degradeLevel})")
            return
        }
        val file = QuiltController.cachedFile(name) ?: return // not on disk: nothing to prefetch
        val json = File(file.parentFile, "$name.json")
        if (!json.isFile) return
        val m = runCatching { QuiltManifest.fromJson(json.readText()) }.getOrNull() ?: return
        // Registry flips resolved ONCE (flipsFor logs per call — the old
        // double call inside the decode loop spammer 3 log lines per prefetch).
        val nFlips = QuiltController.flipsFor(name)
        val tileBytes = m.tileWidth.toLong() * m.tileHeight * 4L
        if (!policy.canPrefetch(tileBytes * 2)) {
            Log.i(TAG, "neighbor prefetch skipped (budget headroom ${policy.decoded.headroom()}B < ${tileBytes * 2}B)")
            return
        }
        // At most ONE neighbour held: replace any previous (releasing its bytes).
        synchronized(neighborTiles) {
            val it = neighborTiles.entries.iterator()
            while (it.hasNext()) {
                val e = it.next()
                e.value.values.forEach { b -> policy.decoded.release(b.byteCount.toLong()) }
                it.remove()
            }
        }
        Thread({
            runCatching {
                val dec = BitmapRegionDecoder.newInstance(file.absolutePath, false) ?: return@runCatching
                val center = ParallaxCore.nMax(m.cols, m.rows) / 2
                val blend = ParallaxCore.blendAt(center.toDouble(), m.cols, m.rows, nFlips)
                val out = mutableMapOf<Int, Bitmap>()
                val opts = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                    inMutable = true
                }
                for (n in listOf(blend.cells[0].n, blend.cells[1].n)) {
                    val vr = ParallaxCore.viewNumberToRaster(n.toDouble(), m.cols, m.rows, nFlips)
                    val bmp = dec.decodeRegion(
                        Rect(vr.rc * m.tileWidth, vr.rr * m.tileHeight, (vr.rc + 1) * m.tileWidth, (vr.rr + 1) * m.tileHeight),
                        opts,
                    ) ?: continue
                    out[n] = bmp
                }
                dec.recycle()
                if (out.isEmpty()) return@runCatching
                synchronized(neighborTiles) {
                    // re-check budget with ACTUAL bytes (estimate may differ)
                    val bytes = out.values.sumOf { it.byteCount.toLong() }
                    if (policy.decoded.usedBytes + bytes > policy.decoded.limitBytes) {
                        out.values.forEach { it.recycle() }
                        Log.i(TAG, "neighbor prefetch dropped (actual $bytes B over budget)")
                        return@runCatching
                    }
                    neighborTiles[name] = out
                    policy.decoded.admit(bytes)
                    Log.i(TAG, "neighbor prefetch ok: $name views=${out.keys} ${bytes / 1024}KB")
                }
            }.onFailure {
                Log.w(TAG, "neighbor prefetch failed for $name: ${it.message}")
            }
        }, "quilt-neighbor-prefetch").apply { isDaemon = true }.start()
    }

    /**
     * RESET-degrade action (switch-speedup §1-6 ladder step 3): drop ALL
     * decoded state (textures/caches/neighbor) and restart the CURRENT quilt
     * from its file. Called by the stage via [QuiltController.onDegradeHook].
     * Main thread expected (geometry rebuild); prepare runs on Main too —
     * region-decoder creation is cheap (no pixel decode).
     */
    fun hardResetToCurrentQuilt() {
        val m = manifest ?: return
        val f = currentQuiltFile ?: return
        Log.i(TAG, "memory RESET: dropping all decoded state, restarting ${m.name}")
        synchronized(neighborTiles) { neighborTiles.clear() } // bytes dropped with resetUsage below
        tileGeneration++
        synchronized(tileInFlight) { tileInFlight.clear() }
        tileTextures.values.forEach { runCatching { it.close() } }
        tileTextures.clear(); texLru.clear(); texEntryBytes.clear()
        texAView = -1; texBView = -1
        synchronized(decodedTiles) { decodedTiles.clear() }
        QuiltController.memoryPolicy.decoded.resetUsage()
        QuiltController.memoryPolicy.tex.resetUsage()
        prepareQuilt(f, m)
        attachQuiltAssets()
    }

    /** Per-frame head application (SpatialView update). */
    fun applyHeadPose(qx: Double, qy: Double, qz: Double, qw: Double) {
        val yawRight = HeadPoseParallax.dyawRightFromQuat(qx, qy, qz, qw)
        val pitchUp = HeadPoseParallax.dyUpFromQuat(qx, qy, qz, qw)
        if (calib == null) {
            calib = HeadPoseParallax.Calibration(yawRightRad = yawRight, pitchUpRad = pitchUp)
            Log.i(TAG, "head calibration captured: yaw=${Math.toDegrees(yawRight)}° pitch=${Math.toDegrees(pitchUp)}°")
        }
        val m = manifest ?: return
        val frame = HeadPoseParallax.fromHeadPose(
            yawRightRad = yawRight,
            pitchUpRad = pitchUp,
            calib = calib!!,
            cols = m.cols,
            rows = m.rows,
            cfg = headCfg,
        )
        viewN = frame.n
        rollDeg = frame.rollDeg
        yawRightDeg = Math.toDegrees(yawRight - (calib!!.yawRightRad))
        pitchUpDeg = Math.toDegrees(pitchUp - (calib!!.pitchUpRad))

        // blend cells (M0.1 two-neighbour mix)
        val blend = ParallaxCore.blendAt(frame.n, m.cols, m.rows, flips)
        blendI0 = blend.cells[0].n
        blendI1 = blend.cells[1].n
        blendFu = blend.cells[1].w

        // per-view crop textures: assign when the integer cells change
        if (regionDecoder != null) {
            if (blendI0 != texAView) {
                ensureTileTexture(blendI0)?.let {
                    matA?.setBaseColorTexture(it)
                    texAView = blendI0
                    Log.i(TAG, "TEX-A i0=$blendI0")
                }
            }
            if (blendI1 != texBView) {
                ensureTileTexture(blendI1)?.let {
                    matB?.setBaseColorTexture(it)
                    texBView = blendI1
                    Log.i(TAG, "TEX-B i1=$blendI1")
                }
            }
            // keep the neighbourhood warm for the upcoming fu crossing
            prefetchNeighborhood(blendI0, blendI1)
        }
        // Blend weight via OpacityControllerComponent on qa (front quad).
        opA?.opacity = if (DEBUG_FIXED_FU >= 0f) DEBUG_FIXED_FU else (1.0 - blendFu).toFloat()

        // roll: rotate the whole frame about its normal (hung-picture stand-in)
        rollPivot?.components[TransformComponent::class.java]?.setEulerAngles(
            EulerAngles(0f, 0f, frame.rollDeg.toFloat()),
        )

        // fps
        frameCount++
        val now = System.currentTimeMillis()
        if (now - lastFpsAt >= 1000) {
            fps = frameCount * 1000 / max(1, (now - lastFpsAt).toInt())
            frameCount = 0
            lastFpsAt = now
        }

        // M1.2 verification evidence: rate-limited (2 Hz) pose → n/roll log
        if (now - lastPoseLogAt >= 500) {
            lastPoseLogAt = now
            Log.i(
                TAG,
                String.format(
                    "POSE n=%.3f roll=%+.3f yaw=%+.2f pitch=%+.2f views=%d|%d fu=%.3f",
                    viewN, rollDeg, yawRightDeg, pitchUpDeg, blendI0, blendI1, blendFu,
                ),
            )
        }
    }

    /**
     * Design pass (P0-5): minimal product caption for the HUD — the two facts
     * the viewer actually wants (view number, in-plane roll). The full debug
     * string stays in [hudText] behind the dev-mode toggle.
     */
    /**
     * Minimal product caption (design pass P0-5): view number + roll only —
     * the two facts a viewer wants; full telemetry lives in [hudText].
     */
    fun hudCaption(): String {
        val nStr = if (viewN.isNaN()) "—" else String.format("%.2f", viewN)
        val rollStr = if (rollDeg.isNaN()) "—" else String.format("%+.1f°", rollDeg)
        return "n $nStr · roll $rollStr"
    }

    /**
     * Full debug telemetry (n / views / roll / nMax / fps / yaw / pitch /
     * status), shown only behind the dev-mode "Debug HUD" toggle in the (…)
     * settings sheet — product UI stays deduplicated (design §3.4).
     */
    fun hudText(): String {
        val m = manifest
        val nStr = if (viewN.isNaN()) "—" else String.format("%.2f", viewN)
        val rollStr = if (rollDeg.isNaN()) "—" else String.format("%+.2f°", rollDeg)
        val yawStr = if (yawRightDeg.isNaN()) "—" else String.format("%+.1f°", yawRightDeg)
        val pitchStr = if (pitchUpDeg.isNaN()) "—" else String.format("%+.1f°", pitchUpDeg)
        val viewsStr = if (blendI0 < 0) "—" else "$blendI0|$blendI1"
        val nMaxStr = m?.let { ParallaxCore.nMax(it.cols, it.rows) }?.toString() ?: "—"
        return "n=$nStr  views=$viewsStr  roll=$rollStr  nMax=$nMaxStr  fps=$fps\n" +
            "yaw=$yawStr  pitch=$pitchStr  ${statusText}"
    }

    /**
     * Tear everything down (textures, materials, decoder, entities, worker).
     *
     * Audit note (CODE_REVIEW.md B3): currently NOT wired into any dispose
     * path — the stage outlives the process, so nothing calls this yet. Kept
     * for the M2.2 frame-swap/dispose discipline (and as the reference for
     * what a quilt switch must release — [buildFrameGeometry] mirrors it).
     */
    fun release() {
        tileTextures.values.forEach { runCatching { it.close() } }
        tileTextures.clear(); texLru.clear(); texEntryBytes.clear()
        tileGeneration++
        synchronized(tileInFlight) { tileInFlight.clear() }
        synchronized(decodedTiles) { decodedTiles.clear() }
        synchronized(neighborTiles) { neighborTiles.clear() }
        warmTargets = null
        currentQuiltFile = null
        QuiltController.memoryPolicy.decoded.resetUsage()
        QuiltController.memoryPolicy.tex.resetUsage()
        runCatching { tileExecutor.shutdownNow() }
        matA?.let { runCatching { it.close() } }
        matB?.let { runCatching { it.close() } }
        woodMat?.let { runCatching { it.close() } }; woodMat = null
        woodNormalTex?.let { runCatching { it.close() } }; woodNormalTex = null
        woodRoughTex?.let { runCatching { it.close() } }; woodRoughTex = null
        lightEntity?.destroy(); lightEntity = null
        opA = null
        runCatching { regionDecoder?.recycle() }
        regionDecoder = null
        backing?.destroy(); quadA?.destroy(); quadB?.destroy()
        borderEntities.forEach { it.destroy() }
        tapEntity?.destroy(); tapEntity = null
        root?.destroy()
        root = null; rollPivot = null
    }
}
