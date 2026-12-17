package com.pico.quilt.app.content

import android.app.Activity
import android.content.pm.PackageManager
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.pico.quilt.app.net.QuiltController
import com.pico.quilt.app.platform.NativeEyeProbe
import com.pico.quilt.app.render.HeadPoseParallax
import com.pico.quilt.app.render.PerEyeParallax
import com.pico.spatial.core.container.getSelfSpaceState
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.eye.EyePose
import com.pico.spatial.tracking.eye.EyeTrackingData
import com.pico.spatial.tracking.eye.EyeTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.tracking.hmd.HMDPose
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.stereoImage.StereoImage
import com.pico.spatial.ui.design.stereoImage.TextureLayout
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.ui.platform.Material
import com.pico.spatial.ui.platform.containers.closeStage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * QuiltFrameImmersive — D1 dual-mode (HMD_EYE_DESIGN.md §2) Full Space content.
 *
 * §1.1 container probe (most-dangerous assumption R1/R2/R3): this composable
 * runs after the transport-bar toggle calls `openStage(id = "immersive",
 * style = StageStyle.Mixed)`. It proves three things via logcat + screenshot:
 *   1. getSelfSpaceState() == FULL_SPACE (the Stage open actually switched the
 *      space state — R1);
 *   2. HMDTrackingProvider.supportState migrates NOT_IN_FULL_SPACE (Shared
 *      Space) → SUPPORTED (Full Space) and dataFlow emits per-frame (R5 pre);
 *   3. StageStyle.Mixed keeps the real environment visible (VST equivalence, R3).
 * The panel's "Return to Shared Space" calls closeStage() → the space auto-
 * switches back to Shared Space (the round-trip path, R1/R2).
 *
 * §1.2 eye-tracking permission chain (ACTIVATION): manifest
 * com.picovr.permission.EYE_TRACKING + runtime request + settings guidance
 * (设置>实验室>视线追踪 + 校准); EyeTrackingProvider DIAG logs supportState
 * transitions and dataFlow emissions (combined gaze — the SDK has no per-eye;
 * per-eye = the native spike below).
 *
 * §1-2 native per-eye spike (route A): marker files/demo-eye-native.txt
 * ("sym"/"full"/"live") runs NativeEyeProbe (JNI over libopenxr_api.so's
 * Pxr_GetEyeTrackingData family) and logs the coexistence verdict.
 *
 * §1-4 per-eye stereo probe: REMOVED 2026-12-17 (user ruling: the stereo
 * product container is Shared Space only — "这个是对的"; the immersive
 * duplicate panel was deleted code+install). The stereo-era imports above
 * (ImageBitmap / StereoImage / TextureLayout / LocalPhysicalLengthConverter)
 * are unused leftovers of that removal — kept as-is (zero-risk; cleanup is a
 * user decision, CODE_REVIEW §7); the stereo probe lives ONLY in
 * QuiltFrameStage (StereoProbe machinery, marker files/demo-stereo.txt).
 * See CODE_REVIEW.md §6 for the protected registry.
 */
@Composable
fun QuiltFrameImmersive() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hmdProvider = remember { HMDTrackingProvider() }
    val hmdData by hmdProvider.dataFlow.collectAsState(
        initial = HMDTrackingData(HMDPose(Vector3.ZERO, Quat.identity()), 0L),
    )
    var status by remember { mutableStateOf("probing…") }

    // ── §1.2 eye tracking: permission + provider DIAG ────────────────────────
    val eyeProvider = remember { EyeTrackingProvider() }
    val eyeData by eyeProvider.dataFlow.collectAsState(
        initial = EyeTrackingData(EyePose(Vector3.ZERO, Quat.identity()), 0L),
    )
    var eyePermGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context, "com.picovr.permission.EYE_TRACKING",
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var eyeDiag by remember { mutableStateOf("") }
    var eyeEmits by remember { mutableStateOf(0) }

    // ── §1.1 probe log (once): space state + HMD/eye support-start states ────
    LaunchedEffect(Unit) {
        val space = runCatching { context.getSelfSpaceState() }.getOrNull()
        android.util.Log.i("QuiltFrame", "immersive space state=$space (expect FULL_SPACE)")
        android.util.Log.i(
            "QuiltFrame",
            "immersive HMD pre-start supportState=${hmdProvider.supportState} state=${hmdProvider.state}",
        )
        val res = hmdProvider.start()
        android.util.Log.i(
            "QuiltFrame",
            "immersive HMD start=$res supportState=${hmdProvider.supportState} state=${hmdProvider.state}",
        )
        // Eye tracking DIAG (R4): supportState should migrate WITHOUT_PERMISSION
        // → SUPPORTED once the permission + headset setting are in place.
        android.util.Log.i(
            "QuiltFrame",
            "immersive eye permGranted=$eyePermGranted pre-start supportState=${eyeProvider.supportState} state=${eyeProvider.state}",
        )
        val eyeRes = runCatching { eyeProvider.start() }
            .onFailure { android.util.Log.w("QuiltFrame", "immersive eye start threw: ${it.message}") }
            .getOrNull()
        android.util.Log.i(
            "QuiltFrame",
            "immersive eye start=$eyeRes supportState=${eyeProvider.supportState} state=${eyeProvider.state}",
        )
        status = "space=$space\nsupport=${hmdProvider.supportState}\nstate=${hmdProvider.state}"
    }
    DisposableEffect(hmdProvider, eyeProvider) {
        onDispose {
            hmdProvider.stop()
            eyeProvider.stop()
        }
    }

    // Permission request (runtime chain): ask once on entry when missing; if
    // the context is not an Activity, fall back to settings guidance only.
    LaunchedEffect(Unit) {
        if (!eyePermGranted) {
            val activity = context as? Activity
            if (activity != null) {
                android.util.Log.i("QuiltFrame", "immersive eye requesting EYE_TRACKING permission")
                runCatching {
                    androidx.core.app.ActivityCompat.requestPermissions(
                        activity,
                        arrayOf("com.picovr.permission.EYE_TRACKING"),
                        0xE7E,
                    )
                }.onFailure { android.util.Log.w("QuiltFrame", "eye permission request failed: ${it.message}") }
                // Poll the grant (no result-plumbing needed for a diagnostic).
                var waited = 0
                while (waited < 15000 && !eyePermGranted) {
                    delay(1000)
                    waited += 1000
                    val granted = ContextCompat.checkSelfPermission(
                        context, "com.picovr.permission.EYE_TRACKING",
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        eyePermGranted = true
                        android.util.Log.i("QuiltFrame", "immersive eye permission GRANTED after ${waited}ms")
                    }
                }
                if (!eyePermGranted) {
                    android.util.Log.i(
                        "QuiltFrame",
                        "immersive eye permission still missing — guide: 设置>实验室>视线追踪 + 校准",
                    )
                }
            } else {
                android.util.Log.w(
                    "QuiltFrame",
                    "immersive eye permission missing and context is not an Activity — guidance only",
                )
            }
        }
    }

    // Eye dataFlow DIAG: emission count + first samples (combined gaze).
    LaunchedEffect(eyeData) {
        eyeEmits++
        if (eyeEmits <= 3 || eyeEmits % 120 == 1) {
            val p = eyeData.eyePose.position
            val r = eyeData.eyePose.rotation
            android.util.Log.i(
                "QuiltFrame",
                "immersive eye dataFlow emits=$eyeEmits pos=(${p.x},${p.y},${p.z}) " +
                    "rot=(${r.x},${r.y},${r.z},${r.w}) ts=${eyeData.timestamp}",
            )
        }
        eyeDiag = "eye: emits=$eyeEmits perm=$eyePermGranted\nsupport=${eyeProvider.supportState}"
    }

    // ── §1.1/§1.3 HMD per-frame emission (throttled log) + calibration ───────
    var emits by remember { mutableStateOf(0) }
    var calib by remember { mutableStateOf<HeadPoseParallax.Calibration?>(null) }
    var dyawRad by remember { mutableStateOf(Double.NaN) }
    LaunchedEffect(hmdData) {
        emits++
        val q = hmdData.hmdPose.rotation
        val yaw = HeadPoseParallax.dyawRightFromQuat(
            q.x.toDouble(), q.y.toDouble(), q.z.toDouble(), q.w.toDouble(),
        )
        val pitch = HeadPoseParallax.dyUpFromQuat(
            q.x.toDouble(), q.y.toDouble(), q.z.toDouble(), q.w.toDouble(),
        )
        val c = calib
        if (c == null) {
            val nc = HeadPoseParallax.Calibration(yawRightRad = yaw, pitchUpRad = pitch)
            calib = nc
            android.util.Log.i(
                "QuiltFrame",
                "immersive HMD calibration captured: yaw=${Math.toDegrees(yaw)}° pitch=${Math.toDegrees(pitch)}°",
            )
        } else {
            dyawRad = yaw - c.yawRightRad
        }
        if (emits % 120 == 1) {
            android.util.Log.i(
                "QuiltFrame",
                "immersive HMD dataFlow emits=$emits pos=(${hmdData.hmdPose.position.x}," +
                    "${hmdData.hmdPose.position.y},${hmdData.hmdPose.position.z}) " +
                    "dyaw=${Math.toDegrees(dyawRad)}°",
            )
        }
    }

    // ── D1 round-trip auto-close test affordance（marker demo-fullspace.txt
    // 内容含 "roundtrip" ⇒ 12 s 后自动 closeStage()，无人值守实证 R1/R2 往返：
    // FULL_SPACE → SHARED_SPACE）。产品路径仍是面板 "Return" 按钮。
    val roundtripMarker = runCatching {
        java.io.File(context.filesDir, "demo-fullspace.txt").readText().trim()
    }.getOrDefault("")
    LaunchedEffect(roundtripMarker) {
        if (!roundtripMarker.contains("roundtrip")) return@LaunchedEffect
        delay(12000)
        android.util.Log.i("QuiltFrame", "marker roundtrip: closeStage() after 12s")
        scope.launch { closeStage() }
    }

    // ── §1-2 native per-eye spike (marker-gated; 收工删 marker) ───────────────
    val eyeNativeMode = runCatching {
        java.io.File(context.filesDir, NativeEyeProbe.MARKER_FILE).readText().trim()
    }.getOrDefault("")
    var nativeProbeStatus by remember { mutableStateOf("") }
    LaunchedEffect(eyeNativeMode) {
        if (eyeNativeMode.isEmpty()) return@LaunchedEffect
        android.util.Log.i("QuiltFrame", "immersive eyenative marker mode=$eyeNativeMode — running probe")
        val verdict = runCatching { NativeEyeProbe.runProbe(context, eyeNativeMode) }
            .onFailure { android.util.Log.w("QuiltFrame", "eyenative probe threw: ${it.message}") }
            .getOrDefault("probe error")
        nativeProbeStatus = verdict
    }

    // ── 用户裁决（2026-12-17 13:3x）：per-eye 立体产品容器 = Shared Space ─────
    // Shared Space 开口位置的双目效果已目视「直接正确」⇒ Full Space 里这张冗余
    // 探针面板已删除（「多出来的这个需要去掉…没有进入 full space 的必要」）。
    // Full Space 仍保留给眼动语义线（gaze 门控 Full Space）；本面板只剩 DIAG。
    // （立体动态对的产品化重写 = 下相 §1，容器 = Shared。）
    val quiltState by QuiltController.state.collectAsState()
    SpatialView(
        modifier = Modifier,
        update = { _, _ -> },
        attachments = {
            AttachmentPanel(id = "status") {
                Column(
                    modifier = Modifier
                        .size(420.dp, 300.dp)
                        .clip(RoundedCornerShape(QuiltTokens.card))
                        .backgroundMaterial(true, Material.Regular)
                        .border(1.dp, QuiltTokens.stroke, RoundedCornerShape(QuiltTokens.card))
                        .padding(QuiltTokens.s16),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "Immersive Full Space",
                        color = PicoTheme.colorScheme.labelPrimary,
                        style = PicoTheme.typography.bodyMedium.copy(fontSize = 22.sp),
                    )
                    Spacer(Modifier.height(QuiltTokens.s8))
                    Text(
                        text = status +
                            (if (eyeDiag.isNotEmpty()) "\n$eyeDiag" else "") +
                            (if (nativeProbeStatus.isNotEmpty()) "\nnative: $nativeProbeStatus" else ""),
                        color = labelSecondary(),
                        style = PicoTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                    )
                    if (!eyePermGranted) {
                        Spacer(Modifier.height(QuiltTokens.s8))
                        Text(
                            text = "Eye tracking: grant permission +\n设置>实验室>视线追踪 + 校准",
                            color = QuiltTokens.amberFg,
                            style = PicoTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                        )
                    }
                    Spacer(Modifier.height(QuiltTokens.s16))
                    Text(
                        text = "Return to Shared Space",
                        color = QuiltTokens.accent,
                        style = PicoTheme.typography.bodyMedium.copy(fontSize = 18.sp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable {
                                scope.launch { closeStage() }
                            }
                            .padding(horizontal = QuiltTokens.s16, vertical = QuiltTokens.s8),
                    )
                }
            }
        },
    ) { content, attachments ->
        val statusPanel = attachments.entity(id = "status")
        statusPanel?.apply {
            components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(0f, 1.55f, -1.2f))
            }
            content.addEntity(this)
        }
    }
}
