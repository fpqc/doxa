#include <android/performance_hint.h>
#include <dlfcn.h>
#include <jni.h>
#include <unistd.h>

// Main thread only. The local NDK predates the API 36 proactive hint.
static APerformanceHintSession *session;
static int (*increase)(APerformanceHintSession *, bool, bool, const char *);

JNIEXPORT jint JNICALL Java_lab_turn_Main_openHint(JNIEnv *env, jobject activity) {
    increase = dlsym(RTLD_DEFAULT, "APerformanceHint_notifyWorkloadIncrease");
    APerformanceHintManager *manager = APerformanceHint_getManager();
    if (!manager || !increase) return -1;
    int32_t tid = gettid();
    session = APerformanceHint_createSession(manager, &tid, 1, 8333333);
    return session ? 0 : -2;
}

JNIEXPORT jint JNICALL Java_lab_turn_Main_increase(JNIEnv *env, jobject activity, jboolean down) {
    return increase(session, true, false, down ? "turnDown" : "turnUp");
}

JNIEXPORT jint JNICALL Java_lab_turn_Main_reportHint(JNIEnv *env, jobject activity, jlong ns) {
    return APerformanceHint_reportActualWorkDuration(session, ns);
}

JNIEXPORT void JNICALL Java_lab_turn_Main_closeHint(JNIEnv *env, jobject activity) {
    APerformanceHint_closeSession(session);
    session = NULL;
}
