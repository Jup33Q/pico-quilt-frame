package com.pico.quilt.app.platform

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * NativeEyeProbe — diagnostic JNI spike for the PICO XRT per-eye
 * eye-tracking C API (HMD_EYE_DESIGN §4 route A, user ruling 2026-12-17:
 * "per-eye 眼动路线 = A：Native SDK + JNI spike").
 *
 * The Spatial SDK (Kotlin) only exposes a COMBINED gaze (EyePose single
 * position+rotation — proven against the device runtime dex). Per-eye data
 * (left/rightEyeGazeVector, gaze points, openness) exists at the native
 * layer: /system_ext/lib64/libopenxr_api.so exports
 * Pxr_GetEyeTrackingData(1) / Pxr_GetEyeOrientation /
 * Pxr_GetEyeTrackingAutoIPD / Pxr_GetPupilDistance (thin forwarders over a
 * runtime-registered dispatch table; null slot ⇒ rc −8).
 *
 * The spike answers the most dangerous assumptions, empirically on device:
 *   1. linker namespace / SELinux: can an app dlopen the library?
 *   2. COEXISTENCE: are the dispatch slots populated while the Spatial SDK
 *      XR session (HMDTrackingProvider etc.) runs in the same process?
 *   3. data: return codes + raw struct dump (field layout identified by
 *      value shape — no headers needed).
 *
 * Marker-gated (files/demo-eye-native.txt, run-as write/delete; 收工删):
 *   "sym"  — dlopen + dlsym address table only (no calls);
 *   "full" — + Supported/State/AutoIPD/PupilDistance/EyeOrientation calls;
 *   "live" — + StartEyeTracking, 5× GetEyeTrackingData(1) dumps @500 ms,
 *            StopEyeTracking (coexistence observed via the renderer's POSE
 *            log continuing + no crash).
 * Verdict rule (ACTIVATION §1-5): if dlopen fails or slots stay null or the
 * calls conflict with the Spatial SDK ⇒ 停报裁决 (fallback P1 HMD+IPD, no
 * eye tracking needed — PerEyeParallax already lands that route).
 */
object NativeEyeProbe {

    private const val TAG = "QuiltFrame"
    const val MARKER_FILE = "demo-eye-native.txt"
    private const val LIB_PATH = "/system_ext/lib64/libopenxr_api.so"

    private val SYMBOLS = listOf(
        "Pxr_GetEyeTrackingSupported",
        "Pxr_GetEyeTrackingState",
        "Pxr_StartEyeTracking",
        "Pxr_StopEyeTracking",
        "Pxr_GetEyeTrackingData",
        "Pxr_GetEyeTrackingData1",
        "Pxr_GetEyeOrientation",
        "Pxr_GetEyeTrackingAutoIPD",
        "Pxr_GetPupilDistance",
    )

    // ── JNI (eye_probe.c) ────────────────────────────────────────────────────
    private external fun nativeDlopen(path: String): Long
    private external fun nativeDlsym(handle: Long, name: String): Long
    private external fun nativeCallInt(sym: Long, arg: Long): Int
    private external fun nativeCallDump(sym: Long, out: FloatArray): Int
    private external fun nativeCallFloatBits(sym: Long): Int

    private val jniLoaded: Boolean by lazy {
        runCatching { System.loadLibrary("eye_probe") }
            .onFailure { Log.w(TAG, "eyenative JNI library load failed: ${it.message}") }
            .isSuccess
    }

    /**
     * Run the probe sequence (BACKGROUND thread). Returns a short verdict
     * string for the immersive panel UI. Never throws — every step is
     * runCatching-wrapped and logged.
     */
    suspend fun runProbe(context: Context, mode: String): String = withContext(Dispatchers.IO) {
        if (!jniLoaded) {
            Log.w(TAG, "eyenative: JNI library not loaded — abort")
            return@withContext "JNI library load failed"
        }
        Log.i(TAG, "eyenative probe start mode=$mode")

        // 1. dlopen (absolute path first, then bare soname fallback).
        var handle = runCatching { nativeDlopen(LIB_PATH) }.getOrDefault(0L)
        if (handle == 0L) {
            handle = runCatching { nativeDlopen("libopenxr_api.so") }.getOrDefault(0L)
        }
        if (handle == 0L) {
            Log.w(TAG, "eyenative verdict: dlopen FAILED (namespace/SELinux?) — P1 fallback")
            return@withContext "dlopen failed — see logcat eyenative"
        }

        // 2. symbol table.
        val syms = LinkedHashMap<String, Long>()
        for (name in SYMBOLS) {
            val addr = runCatching { nativeDlsym(handle, name) }.getOrDefault(0L)
            syms[name] = addr
            Log.i(TAG, "eyenative sym $name = " + (if (addr == 0L) "NULL" else "0x${addr.toString(16)}"))
        }
        if (mode == "sym") {
            val found = syms.values.count { it != 0L }
            Log.i(TAG, "eyenative verdict(mode=sym): $found/${syms.size} symbols resolved")
            return@withContext "symbols: $found/${syms.size} resolved"
        }

        val supported = syms["Pxr_GetEyeTrackingSupported"] ?: 0L
        val state = syms["Pxr_GetEyeTrackingState"] ?: 0L

        // 3. cheap read-only calls.
        if (supported != 0L) {
            val rc = runCatching { nativeCallInt(supported, 0L) }.getOrDefault(Int.MIN_VALUE)
            Log.i(TAG, "eyenative GetEyeTrackingSupported rc=$rc")
        }
        if (state != 0L) {
            val rc = runCatching { nativeCallInt(state, 0L) }.getOrDefault(Int.MIN_VALUE)
            Log.i(TAG, "eyenative GetEyeTrackingState rc=$rc")
        }
        for (name in listOf("Pxr_GetEyeTrackingAutoIPD", "Pxr_GetPupilDistance")) {
            val sym = syms[name] ?: continue
            val out = FloatArray(8)
            val rc = runCatching { nativeCallDump(sym, out) }.getOrDefault(Int.MIN_VALUE)
            val bits = runCatching { nativeCallFloatBits(sym) }.getOrDefault(Int.MIN_VALUE)
            Log.i(
                TAG,
                "eyenative $name rc=$rc floatBits=${Float.fromBits(bits)} " +
                    "dump=[${out.take(4).joinToString(", ") { String.format("%.5f", it) }}]",
            )
        }
        val orientation = syms["Pxr_GetEyeOrientation"] ?: 0L
        if (orientation != 0L) {
            val out = FloatArray(16)
            val rc = runCatching { nativeCallDump(orientation, out) }.getOrDefault(Int.MIN_VALUE)
            Log.i(
                TAG,
                "eyenative GetEyeOrientation rc=$rc dump=[${out.take(8).joinToString(", ") { String.format("%.4f", it) }}]",
            )
        }

        if (mode != "live") {
            Log.i(TAG, "eyenative probe done (mode=$mode)")
            return@withContext "probe done (mode=$mode) — see logcat eyenative"
        }

        // 4. live loop: start → sample → stop (coexistence observed via the
        //    renderer's POSE log continuing + no crash).
        val start = syms["Pxr_StartEyeTracking"] ?: 0L
        val stop = syms["Pxr_StopEyeTracking"] ?: 0L
        val getData = syms["Pxr_GetEyeTrackingData"] ?: 0L
        val getData1 = syms["Pxr_GetEyeTrackingData1"] ?: 0L
        var startRc = Int.MIN_VALUE
        if (start != 0L) {
            startRc = runCatching { nativeCallInt(start, 0L) }.getOrDefault(Int.MIN_VALUE)
            Log.i(TAG, "eyenative StartEyeTracking rc=$startRc")
        }
        for (i in 0 until 5) {
            delay(500)
            for ((name, sym) in listOf("Pxr_GetEyeTrackingData" to getData, "Pxr_GetEyeTrackingData1" to getData1)) {
                if (sym == 0L) continue
                val out = FloatArray(32)
                val rc = runCatching { nativeCallDump(sym, out) }.getOrDefault(Int.MIN_VALUE)
                Log.i(
                    TAG,
                    "eyenative sample#$i $name rc=$rc dump=[${out.take(16).joinToString(", ") { String.format("%.4f", it) }}]",
                )
            }
        }
        if (stop != 0L) {
            val stopRc = runCatching { nativeCallInt(stop, 0L) }.getOrDefault(Int.MIN_VALUE)
            Log.i(TAG, "eyenative StopEyeTracking rc=$stopRc")
        }
        val verdict = "live done: start=$startRc — see logcat eyenative samples"
        Log.i(TAG, "eyenative verdict: $verdict")
        verdict
    }
}