// JNI entry points for libgigglycast.so: library load + build introspection.
// The AirPlay engine's entry points live in engine/gc_engine.cpp.
//
// Copyright (C) 2026 Giggly Cast contributors. GPL-3.0-or-later.

#include <jni.h>
#include <android/log.h>

#define LOG_TAG "gigglycast-native"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

namespace {
JavaVM* g_vm = nullptr;

constexpr const char* compiledAbi() {
#if defined(__aarch64__)
    return "arm64-v8a";
#elif defined(__ARM_ARCH_7A__) && defined(__ARM_NEON__)
    return "armeabi-v7a+neon";
#elif defined(__arm__)
    return "armeabi-v7a";
#elif defined(__x86_64__)
    return "x86_64";
#elif defined(__i386__)
    return "x86";
#else
    return "unknown";
#endif
}
}  // namespace

/** The process JavaVM, used by engine threads to attach themselves. */
JavaVM* gc_vm() { return g_vm; }

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void* /*reserved*/) {
    g_vm = vm;
    LOGI("libgigglycast %s loaded (%s)", GC_VERSION, compiledAbi());
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT jstring JNICALL
Java_io_github_gigglycast_nativebridge_NativeBridge_nativeVersion(JNIEnv* env, jclass) {
    return env->NewStringUTF(GC_VERSION);
}

extern "C" JNIEXPORT jstring JNICALL
Java_io_github_gigglycast_nativebridge_NativeBridge_nativeAbi(JNIEnv* env, jclass) {
    return env->NewStringUTF(compiledAbi());
}
