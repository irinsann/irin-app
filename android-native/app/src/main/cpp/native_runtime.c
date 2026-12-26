#include <jni.h>
#if !defined(__aarch64__)
#error Irin is built only for ARM64
#endif
JNIEXPORT jstring JNICALL Java_im_irin_app_NativeRuntime_architecture(JNIEnv *env, jclass type) {
    (void)type;
    return (*env)->NewStringUTF(env, "arm64-v8a");
}
