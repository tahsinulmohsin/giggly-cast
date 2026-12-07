// Giggly Cast: JNI wrapper for Apple's ALAC decoder (Apache-2.0, third_party/alac).
// Android has no platform ALAC decoder; AirPlay uses ALAC for audio-only streaming (music).
//
// Copyright (C) 2026 Giggly Cast contributors. GPL-3.0-or-later.

#include <jni.h>
#include <new>

#include "ALACBitUtilities.h"
#include "ALACDecoder.h"

namespace {
struct Alac {
    ALACDecoder decoder;
    uint32_t channels = 2;
    uint32_t frameLength = 352;
};
}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_io_github_gigglycast_media_AlacDecoder_nativeCreate(JNIEnv* env, jclass, jbyteArray jcookie) {
    jsize n = env->GetArrayLength(jcookie);
    jbyte* cookie = env->GetByteArrayElements(jcookie, nullptr);
    auto* a = new (std::nothrow) Alac();
    if (!a) { env->ReleaseByteArrayElements(jcookie, cookie, JNI_ABORT); return 0; }
    int32_t status = a->decoder.Init(cookie, (uint32_t) n);
    env->ReleaseByteArrayElements(jcookie, cookie, JNI_ABORT);
    if (status != 0 || a->decoder.mConfig.bitDepth != 16) { delete a; return 0; }
    a->channels = a->decoder.mConfig.numChannels;
    a->frameLength = a->decoder.mConfig.frameLength;
    return reinterpret_cast<jlong>(a);
}

/**
 * Decodes one ALAC packet from direct buffer [in] (len bytes) into [out] as interleaved
 * 16-bit PCM. Returns the number of bytes written, or -1 on a corrupt packet.
 */
extern "C" JNIEXPORT jint JNICALL
Java_io_github_gigglycast_media_AlacDecoder_nativeDecode(JNIEnv* env, jclass, jlong handle,
                                                         jobject in, jint len, jbyteArray out) {
    auto* a = reinterpret_cast<Alac*>(handle);
    auto* src = static_cast<uint8_t*>(env->GetDirectBufferAddress(in));
    if (!a || !src || len <= 0) return -1;
    jsize cap = env->GetArrayLength(out);
    uint32_t needed = a->frameLength * a->channels * 2;
    if ((uint32_t) cap < needed) return -1;

    jbyte* dst = env->GetByteArrayElements(out, nullptr);
    BitBuffer bits;
    BitBufferInit(&bits, src, (uint32_t) len);
    uint32_t samples = 0;
    int32_t status = a->decoder.Decode(&bits, reinterpret_cast<uint8_t*>(dst), a->frameLength,
                                       a->channels, &samples);
    env->ReleaseByteArrayElements(out, dst, 0);
    if (status != 0) return -1;
    return (jint) (samples * a->channels * 2);
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_gigglycast_media_AlacDecoder_nativeDestroy(JNIEnv*, jclass, jlong handle) {
    delete reinterpret_cast<Alac*>(handle);
}
