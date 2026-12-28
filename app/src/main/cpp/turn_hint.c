#include <android/performance_hint.h>
#include <dlfcn.h>
#include <jni.h>
#include <stdint.h>
#include <unistd.h>

// The session belongs to the composing UI thread. The proactive call only
// exists from API 36 and some devices cannot create hint sessions at all.
static int (*increase)(APerformanceHintSession *, bool, bool, const char *);

JNIEXPORT jlong JNICALL
Java_io_github_fpqc_doxa_epubreader_TurnHintBridge_open(JNIEnv *env, jobject self, jlong target) {
    APerformanceHintManager *manager = APerformanceHint_getManager();
    if (!manager || target <= 0) return 0;
    increase = dlsym(RTLD_DEFAULT, "APerformanceHint_notifyWorkloadIncrease");
    if (!increase) return 0;
    int32_t tid = gettid();
    return (jlong)(intptr_t)APerformanceHint_createSession(manager, &tid, 1, target);
}

JNIEXPORT jint JNICALL
Java_io_github_fpqc_doxa_epubreader_TurnHintBridge_request(JNIEnv *env, jobject self, jlong handle) {
    return increase((APerformanceHintSession *)(intptr_t)handle, true, false, "DoxaPageTurn");
}

JNIEXPORT jint JNICALL
Java_io_github_fpqc_doxa_epubreader_TurnHintBridge_report(JNIEnv *env, jobject self, jlong handle, jlong duration) {
    return APerformanceHint_reportActualWorkDuration((APerformanceHintSession *)(intptr_t)handle, duration);
}

JNIEXPORT void JNICALL
Java_io_github_fpqc_doxa_epubreader_TurnHintBridge_close(JNIEnv *env, jobject self, jlong handle) {
    APerformanceHint_closeSession((APerformanceHintSession *)(intptr_t)handle);
}
