/*
 * eye_probe.c — native per-eye eye-tracking spike (HMD_EYE_DESIGN §4 route A,
 * ACTIVATION §1-2). Diagnostic JNI probe for the PICO XRT eye-tracking C API
 * exported by /system_ext/lib64/libopenxr_api.so:
 *
 *   Pxr_GetEyeTrackingSupported / Pxr_GetEyeTrackingState /
 *   Pxr_StartEyeTracking / Pxr_StopEyeTracking /
 *   Pxr_GetEyeTrackingData(1) / Pxr_GetEyeOrientation /
 *   Pxr_GetEyeTrackingAutoIPD / Pxr_GetPupilDistance
 *
 * The libopenxr_api.so entry points are thin forwarders (AArch64 disassembly:
 * GOT-slot function pointer, null ⇒ -8); the implementation is registered at
 * runtime. The spike answers, empirically on device:
 *   1. can an app process dlopen the library (linker namespace / SELinux)?
 *   2. is the dispatch table populated while the Spatial SDK XR session runs
 *      (coexistence — the most dangerous assumption)?
 *   3. what do the calls return, and what is the PxrEyeTrackingData_ layout
 *      (dumped as raw floats — no header needed; gaze vectors / gaze points /
 *      openness identified by value shape)?
 *
 * Calling convention note: on AArch64 the first integer/pointer argument goes
 * in x0, so `int f(void*)` wrappers cover f(), f(int) and f(ptr) signatures;
 * float-RETURNING functions are captured via nativeCallFloatBits (s0/d0).
 * Every call logs its return code; -8 = dispatch slot not registered.
 */
#include <jni.h>
#include <dlfcn.h>
#include <android/log.h>
#include <stdint.h>
#include <string.h>

#define TAG "QuiltFrame"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)

#define MAX_DUMP_FLOATS 64

JNIEXPORT jlong JNICALL
Java_com_pico_quilt_app_platform_NativeEyeProbe_nativeDlopen(
        JNIEnv *env, jclass clazz, jstring path) {
    (void) clazz;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    if (p == NULL) return 0;
    void *h = dlopen(p, RTLD_NOW | RTLD_LOCAL);
    if (h == NULL) {
        LOGW("eyenative dlopen(%s) FAILED: %s", p, dlerror());
    } else {
        LOGI("eyenative dlopen(%s) ok handle=%p", p, h);
    }
    (*env)->ReleaseStringUTFChars(env, path, p);
    return (jlong) (intptr_t) h;
}

JNIEXPORT jlong JNICALL
Java_com_pico_quilt_app_platform_NativeEyeProbe_nativeDlsym(
        JNIEnv *env, jclass clazz, jlong handle, jstring name) {
    (void) clazz;
    void *h = (void *) (intptr_t) handle;
    const char *n = (*env)->GetStringUTFChars(env, name, NULL);
    if (n == NULL) return 0;
    void *s = (h != NULL) ? dlsym(h, n) : NULL;
    if (s == NULL) {
        LOGW("eyenative dlsym(%s) -> NULL", n);
    }
    (*env)->ReleaseStringUTFChars(env, name, n);
    return (jlong) (intptr_t) s;
}

/* Generic int-returning call: int f(void* arg). Covers f()/f(int)/f(ptr). */
JNIEXPORT jint JNICALL
Java_com_pico_quilt_app_platform_NativeEyeProbe_nativeCallInt(
        JNIEnv *env, jclass clazz, jlong sym, jlong arg) {
    (void) env; (void) clazz;
    if (sym == 0) return INT32_MIN;
    typedef jint (*fn_t)(void *);
    return ((fn_t) (intptr_t) sym) ((void *) (intptr_t) arg);
}

/*
 * Dump-style call: int f(void* buf) writing a struct. Zeroes a 256-byte
 * buffer, calls, copies up to maxFloats floats into `out` (raw struct view —
 * the Kotlin side logs them and identifies fields by value shape). Returns
 * the function's int rc (INT32_MIN = symbol missing).
 */
JNIEXPORT jint JNICALL
Java_com_pico_quilt_app_platform_NativeEyeProbe_nativeCallDump(
        JNIEnv *env, jclass clazz, jlong sym, jfloatArray out) {
    (void) clazz;
    if (sym == 0 || out == NULL) return INT32_MIN;
    jsize n = (*env)->GetArrayLength(env, out);
    if (n <= 0) return INT32_MIN;
    jsize copy = (n < MAX_DUMP_FLOATS) ? n : MAX_DUMP_FLOATS;
    float buf[MAX_DUMP_FLOATS];
    memset(buf, 0, sizeof(buf));
    typedef jint (*fn_t)(void *);
    jint rc = ((fn_t) (intptr_t) sym) ((void *) buf);
    (*env)->SetFloatArrayRegion(env, out, 0, copy, buf);
    return rc;
}

/* Float-returning call: float f(void). Returns floatToIntBits(rc-style int). */
JNIEXPORT jint JNICALL
Java_com_pico_quilt_app_platform_NativeEyeProbe_nativeCallFloatBits(
        JNIEnv *env, jclass clazz, jlong sym) {
    (void) env; (void) clazz;
    if (sym == 0) return INT32_MIN;
    typedef float (*fn_t)(void *);
    float r = ((fn_t) (intptr_t) sym) (NULL);
    union { float f; int32_t i; } u;
    u.f = r;
    return (jint) u.i;
}