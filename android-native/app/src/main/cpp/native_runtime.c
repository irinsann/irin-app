#include <jni.h>
#if defined(__aarch64__)
#define IRIN_ABI "arm64-v8a"
#elif defined(__arm__)
#define IRIN_ABI "armeabi-v7a"
#elif defined(__x86_64__)
#define IRIN_ABI "x86_64"
#elif defined(__i386__)
#define IRIN_ABI "x86"
#else
#error Unsupported ABI
#endif
JNIEXPORT jstring JNICALL Java_im_irin_app_NativeRuntime_architecture(JNIEnv *env, jclass type) {
    (void)type;
    return (*env)->NewStringUTF(env, IRIN_ABI);
}
