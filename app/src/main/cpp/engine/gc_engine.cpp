// Giggly Cast: JNI bridge to UxPlay's AirPlay protocol engine (lib/raop).
//
// One engine instance at a time. It owns:
//   - raop_t:  RTSP/HTTP server on TCP, pairing (SRP / Ed25519 / Curve25519), FairPlay,
//              ChaCha20-Poly1305 / AES decryption, RTP mirror + audio receivers, NTP clock.
//   - dnssd_t: the receiver description that the engine echoes in GET /info. Announcing on
//              the network is done in Kotlin (NsdManager) from the TXT records built here.
//
// Engine callbacks run on UxPlay's own pthreads. Each thread is attached to the JVM once
// (as a daemon) and detached by a pthread-key destructor when it exits.
//
// Copyright (C) 2026 Giggly Cast contributors. GPL-3.0-or-later.

#include <jni.h>
#include <android/log.h>
#include <pthread.h>

#include <atomic>
#include <cstring>
#include <mutex>
#include <string>

extern "C" {
#include "global.h"
#include "raop.h"
#include "dnssd.h"
#include "logger.h"
#include "stream.h"
}

#define TAG "gigglycast-engine"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

extern JavaVM* gc_vm();  // from jni_bridge.cpp

namespace {

// ------------------------------------------------------------------------------------------------
// JNI thread plumbing
// ------------------------------------------------------------------------------------------------

pthread_key_t g_env_key;
pthread_once_t g_env_once = PTHREAD_ONCE_INIT;

void detach_thread(void*) { gc_vm()->DetachCurrentThread(); }
void make_env_key() { pthread_key_create(&g_env_key, detach_thread); }

/** JNIEnv for the calling thread, attaching engine threads on first use. */
JNIEnv* thread_env() {
    JNIEnv* env = nullptr;
    if (gc_vm()->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) == JNI_OK) return env;
    if (gc_vm()->AttachCurrentThreadAsDaemon(&env, nullptr) != JNI_OK) return nullptr;
    pthread_once(&g_env_once, make_env_key);
    pthread_setspecific(g_env_key, env);  // non-null value => destructor detaches at thread exit
    return env;
}

/** A Kotlin exception inside a callback must never unwind into C code. */
void swallow_exception(JNIEnv* env, const char* where) {
    if (env->ExceptionCheck()) {
        LOGE("listener threw in %s", where);
        env->ExceptionDescribe();
        env->ExceptionClear();
    }
}

// ------------------------------------------------------------------------------------------------
// Engine state
// ------------------------------------------------------------------------------------------------

struct Listener {
    jobject obj = nullptr;
    jmethodID onClientRequest = nullptr;    // (String deviceId, String model, String name) -> Boolean
    jmethodID onConnectionCount = nullptr;  // (Int open)
    jmethodID onVideoFormat = nullptr;      // (Boolean h265, Int width, Int height) -> Boolean supported
    jmethodID onVideoFrame = nullptr;       // (ByteBuffer annexB, Long ptsNs, Boolean h265, Int nalCount)
    jmethodID onAudioFrame = nullptr;       // (Int ct, ByteBuffer frame, Long ptsNs)
    jmethodID onVideoFlush = nullptr;       // ()
    jmethodID onAudioFlush = nullptr;       // ()
    jmethodID onVolume = nullptr;           // (Float dB, -144 = mute, -30..0)
    jmethodID onMirroring = nullptr;        // (Boolean running)
    jmethodID onConnectionReset = nullptr;  // (Int reason)
};

struct Engine {
    raop_t* raop = nullptr;
    dnssd_t* dnssd = nullptr;
    Listener listener;
    std::string password;
    unsigned short port = 0;
    std::atomic<int> open_connections{0};
    std::atomic<uint64_t> clock_offset{0};  // local clock - sender clock, ns
    std::atomic<double> volume{0.0};
};

std::mutex g_lock;          // guards g_engine pointer (start/stop vs JNI getters)
Engine* g_engine = nullptr;

inline Engine* E(void* cls) { return static_cast<Engine*>(cls); }

/** Maps a sender timestamp onto our local clock (ns), latching the offset on first use. */
uint64_t to_local(Engine* e, uint64_t ntp_time_local, uint64_t ntp_time_remote) {
    uint64_t off = e->clock_offset.load();
    if (off == 0) {
        uint64_t local = ntp_time_local ? ntp_time_local : get_local_time();
        off = local - ntp_time_remote;
        e->clock_offset.store(off);
    }
    return ntp_time_remote + off;
}

// ------------------------------------------------------------------------------------------------
// raop callbacks
// ------------------------------------------------------------------------------------------------

void cb_conn_init(void* cls) {
    Engine* e = E(cls);
    int n = ++e->open_connections;
    if (JNIEnv* env = thread_env()) {
        env->CallVoidMethod(e->listener.obj, e->listener.onConnectionCount, n);
        swallow_exception(env, "onConnectionCount");
    }
}

void cb_conn_destroy(void* cls) {
    Engine* e = E(cls);
    int n = --e->open_connections;
    if (n <= 0) {
        e->open_connections = 0;
        e->clock_offset = 0;  // a new sender has its own clock
        n = 0;
    }
    if (JNIEnv* env = thread_env()) {
        env->CallVoidMethod(e->listener.obj, e->listener.onConnectionCount, n);
        swallow_exception(env, "onConnectionCount");
    }
}

void cb_conn_reset(void* cls, int reason) {
    Engine* e = E(cls);
    LOGW("connection reset, reason %d", reason);
    e->clock_offset = 0;
    if (JNIEnv* env = thread_env()) {
        env->CallVoidMethod(e->listener.obj, e->listener.onConnectionReset, reason);
        swallow_exception(env, "onConnectionReset");
    }
}

void cb_conn_feedback(void*) {}

void cb_report_client_request(void* cls, char* deviceid, char* model, char* name, bool* admit) {
    Engine* e = E(cls);
    *admit = true;
    LOGI("connection request from %s (%s)", name ? name : "?", model ? model : "?");
    JNIEnv* env = thread_env();
    if (!env) return;
    jstring jid = deviceid ? env->NewStringUTF(deviceid) : nullptr;
    jstring jmodel = model ? env->NewStringUTF(model) : nullptr;
    jstring jname = name ? env->NewStringUTF(name) : nullptr;
    jboolean ok = env->CallBooleanMethod(e->listener.obj, e->listener.onClientRequest, jid, jmodel, jname);
    if (env->ExceptionCheck()) {
        swallow_exception(env, "onClientRequest");
        ok = JNI_TRUE;
    }
    *admit = ok == JNI_TRUE;
    if (jid) env->DeleteLocalRef(jid);
    if (jmodel) env->DeleteLocalRef(jmodel);
    if (jname) env->DeleteLocalRef(jname);
}

int cb_video_set_codec_and_size(void* cls, video_codec_t codec, unsigned short width_source,
                                unsigned short height_source, unsigned short, unsigned short,
                                unsigned short width, unsigned short height) {
    Engine* e = E(cls);
    bool h265 = codec == VIDEO_CODEC_H265;
    int w = width ? width : width_source;
    int h = height ? height : height_source;
    LOGI("video format: %s %dx%d", h265 ? "HEVC" : "H.264", w, h);
    JNIEnv* env = thread_env();
    if (!env) return -1;
    jboolean ok = env->CallBooleanMethod(e->listener.obj, e->listener.onVideoFormat, (jboolean) h265, w, h);
    if (env->ExceptionCheck()) {
        swallow_exception(env, "onVideoFormat");
        return -1;
    }
    return ok ? 0 : -1;  // < 0 makes the engine drop the stream
}

/** Annex-B NAL units (00 00 00 01 start codes, SPS/PPS in-band), straight from RTP. */
void cb_video_process(void* cls, raop_ntp_t*, video_decode_struct* data) {
    Engine* e = E(cls);
    JNIEnv* env = thread_env();
    if (!env || data->data_len <= 0) return;
    uint64_t pts = to_local(e, data->ntp_time_local, data->ntp_time_remote);
    // Zero-copy: the buffer is only valid for the duration of this call (see AirPlayEngine.kt).
    jobject buf = env->NewDirectByteBuffer(data->data, data->data_len);
    if (!buf) { swallow_exception(env, "NewDirectByteBuffer"); return; }
    env->CallVoidMethod(e->listener.obj, e->listener.onVideoFrame, buf, (jlong) pts,
                        (jboolean) data->is_h265, (jint) data->nal_count);
    swallow_exception(env, "onVideoFrame");
    env->DeleteLocalRef(buf);
}

/** Decrypted, still-compressed audio: ct 2 = ALAC, 4 = AAC-LC, 8 = AAC-ELD (1 = PCM). */
void cb_audio_process(void* cls, raop_ntp_t*, audio_decode_struct* data) {
    Engine* e = E(cls);
    JNIEnv* env = thread_env();
    if (!env || data->data_len <= 0) return;
    uint64_t pts = to_local(e, data->ntp_time_local, data->ntp_time_remote);
    jobject buf = env->NewDirectByteBuffer(data->data, data->data_len);
    if (!buf) { swallow_exception(env, "NewDirectByteBuffer"); return; }
    env->CallVoidMethod(e->listener.obj, e->listener.onAudioFrame, (jint) data->ct, buf, (jlong) pts);
    swallow_exception(env, "onAudioFrame");
    env->DeleteLocalRef(buf);
}

void cb_video_flush(void* cls) {
    Engine* e = E(cls);
    if (JNIEnv* env = thread_env()) {
        env->CallVoidMethod(e->listener.obj, e->listener.onVideoFlush);
        swallow_exception(env, "onVideoFlush");
    }
}

void cb_audio_flush(void* cls) {
    Engine* e = E(cls);
    if (JNIEnv* env = thread_env()) {
        env->CallVoidMethod(e->listener.obj, e->listener.onAudioFlush);
        swallow_exception(env, "onAudioFlush");
    }
}

void cb_mirror_video_running(void* cls, bool running) {
    Engine* e = E(cls);
    if (JNIEnv* env = thread_env()) {
        env->CallVoidMethod(e->listener.obj, e->listener.onMirroring, (jboolean) running);
        swallow_exception(env, "onMirroring");
    }
}

void cb_video_reset(void* cls, reset_type_t type) {
    // A sender switched streams or tore down mirroring; the decoder restarts on the next SPS.
    LOGI("video reset (type %d)", (int) type);
    cb_video_flush(cls);
}

double cb_audio_set_client_volume(void* cls) { return E(cls)->volume.load(); }

void cb_audio_set_volume(void* cls, float volume) {
    Engine* e = E(cls);
    e->volume = volume;
    if (JNIEnv* env = thread_env()) {
        env->CallVoidMethod(e->listener.obj, e->listener.onVolume, volume);
        swallow_exception(env, "onVolume");
    }
}

/* Password mode (pin_pw = 2): the iPhone asks for the passcode set in Settings. */
const char* cb_passwd(void* cls, int* len) {
    Engine* e = E(cls);
    if (e->password.empty()) { *len = 0; return nullptr; }
    *len = (int) e->password.size();
    return e->password.c_str();
}

/* Callbacks Giggly Cast does not act on. All are set so the engine never calls through NULL. */
void cb_noop(void*) {}
void cb_video_pause(void*) {}
void cb_video_resume(void*) {}
void cb_audio_set_metadata(void*, const void*, int) {}
void cb_audio_set_coverart(void*, const void*, int) {}
void cb_audio_remote_control_id(void*, const char*, const char*) {}
void cb_audio_set_progress(void*, uint32_t*, uint32_t*, uint32_t*) {}
void cb_audio_get_format(void*, unsigned char*, unsigned short*, bool*, bool*, uint64_t*) {}
void cb_display_pin(void*, char*) {}
void cb_register_client(void*, const char*, const char*, const char*) {}
bool cb_check_register(void*, const char*) { return true; }
void cb_export_dacp(void*, const char*, const char*) {}
void cb_on_video_play(void*, const char*, const float) {}
void cb_on_video_scrub(void*, const float) {}
void cb_on_video_rate(void*, const float) {}
void cb_on_video_stop(void*) {}
void cb_on_video_acquire_playback_info(void*, playback_info_t*) {}
float cb_on_video_playlist_remove(void*) { return 0.0f; }
void cb_get_custom_profile(void*, const char** profile) { *profile = nullptr; }

void engine_log(void*, int level, const char* msg) {
    int prio = level <= LOGGER_ERR ? ANDROID_LOG_ERROR
             : level == LOGGER_WARNING ? ANDROID_LOG_WARN
             : level <= LOGGER_INFO ? ANDROID_LOG_INFO : ANDROID_LOG_DEBUG;
    __android_log_write(prio, "uxplay", msg);
}

void fill_callbacks(raop_callbacks_t* cb, Engine* e) {
    memset(cb, 0, sizeof(*cb));
    cb->cls = e;
    cb->audio_process = cb_audio_process;
    cb->video_process = cb_video_process;
    cb->video_pause = cb_video_pause;
    cb->video_resume = cb_video_resume;
    cb->conn_feedback = cb_conn_feedback;
    cb->conn_reset = cb_conn_reset;
    cb->video_reset = cb_video_reset;
    cb->video_set_codec_and_size = cb_video_set_codec_and_size;
    cb->conn_init = cb_conn_init;
    cb->conn_destroy = cb_conn_destroy;
    cb->audio_flush = cb_audio_flush;
    cb->video_flush = cb_video_flush;
    cb->audio_set_client_volume = cb_audio_set_client_volume;
    cb->audio_set_volume = cb_audio_set_volume;
    cb->audio_set_metadata = cb_audio_set_metadata;
    cb->audio_set_coverart = cb_audio_set_coverart;
    cb->audio_stop_coverart_rendering = cb_noop;
    cb->audio_remote_control_id = cb_audio_remote_control_id;
    cb->audio_set_progress = cb_audio_set_progress;
    cb->audio_get_format = cb_audio_get_format;
    cb->mirror_video_running = cb_mirror_video_running;
    cb->report_client_request = cb_report_client_request;
    cb->display_pin = cb_display_pin;
    cb->register_client = cb_register_client;
    cb->check_register = cb_check_register;
    cb->passwd = cb_passwd;
    cb->export_dacp = cb_export_dacp;
    cb->on_video_play = cb_on_video_play;
    cb->on_video_scrub = cb_on_video_scrub;
    cb->on_video_rate = cb_on_video_rate;
    cb->on_video_stop = cb_on_video_stop;
    cb->on_video_acquire_playback_info = cb_on_video_acquire_playback_info;
    cb->on_video_playlist_remove = cb_on_video_playlist_remove;
    cb->get_custom_profile = cb_get_custom_profile;
}

bool bind_listener(JNIEnv* env, jobject listener, Listener* out) {
    jclass cls = env->GetObjectClass(listener);
    out->onClientRequest = env->GetMethodID(cls, "onClientRequest", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Z");
    out->onConnectionCount = env->GetMethodID(cls, "onConnectionCount", "(I)V");
    out->onVideoFormat = env->GetMethodID(cls, "onVideoFormat", "(ZII)Z");
    out->onVideoFrame = env->GetMethodID(cls, "onVideoFrame", "(Ljava/nio/ByteBuffer;JZI)V");
    out->onAudioFrame = env->GetMethodID(cls, "onAudioFrame", "(ILjava/nio/ByteBuffer;J)V");
    out->onVideoFlush = env->GetMethodID(cls, "onVideoFlush", "()V");
    out->onAudioFlush = env->GetMethodID(cls, "onAudioFlush", "()V");
    out->onVolume = env->GetMethodID(cls, "onVolume", "(F)V");
    out->onMirroring = env->GetMethodID(cls, "onMirroring", "(Z)V");
    out->onConnectionReset = env->GetMethodID(cls, "onConnectionReset", "(I)V");
    env->DeleteLocalRef(cls);
    if (env->ExceptionCheck()) return false;  // NoSuchMethodError is pending for the caller
    out->obj = env->NewGlobalRef(listener);
    return true;
}

void destroy_engine(JNIEnv* env, Engine* e) {
    if (!e) return;
    if (e->raop) {
        raop_stop_httpd(e->raop);
        raop_destroy(e->raop);
    }
    if (e->dnssd) dnssd_destroy(e->dnssd);
    if (e->listener.obj) env->DeleteGlobalRef(e->listener.obj);
    delete e;
}

void throw_state(JNIEnv* env, const char* msg) {
    jclass ex = env->FindClass("java/lang/IllegalStateException");
    if (ex) env->ThrowNew(ex, msg);
}

jbyteArray to_bytes(JNIEnv* env, const char* data, int len) {
    jbyteArray out = env->NewByteArray(len);
    if (out && len > 0) env->SetByteArrayRegion(out, 0, len, reinterpret_cast<const jbyte*>(data));
    return out;
}

}  // namespace

// ------------------------------------------------------------------------------------------------
// JNI entry points (io.github.gigglycast.nativebridge.AirPlayEngine)
// ------------------------------------------------------------------------------------------------

extern "C" JNIEXPORT jint JNICALL
Java_io_github_gigglycast_nativebridge_AirPlayEngine_nativeStart(
        JNIEnv* env, jclass, jobject listener, jstring jname, jbyteArray jmac, jstring jkeyfile,
        jstring jpassword, jint width, jint height, jint fps, jint port) {
    std::lock_guard<std::mutex> guard(g_lock);
    if (g_engine) { throw_state(env, "engine already running"); return -1; }
    if (env->GetArrayLength(jmac) != MAX_HWADDR_LEN) { throw_state(env, "hardware address must be 6 bytes"); return -1; }

    auto* e = new Engine();
    if (!bind_listener(env, listener, &e->listener)) { delete e; return -1; }

    const char* name = env->GetStringUTFChars(jname, nullptr);
    const char* keyfile = env->GetStringUTFChars(jkeyfile, nullptr);
    const char* password = env->GetStringUTFChars(jpassword, nullptr);
    e->password = password;
    char mac[MAX_HWADDR_LEN];
    env->GetByteArrayRegion(jmac, 0, MAX_HWADDR_LEN, reinterpret_cast<jbyte*>(mac));

    char device_id[3 * MAX_HWADDR_LEN];
    snprintf(device_id, sizeof(device_id), "%02x:%02x:%02x:%02x:%02x:%02x",
             (unsigned char) mac[0], (unsigned char) mac[1], (unsigned char) mac[2],
             (unsigned char) mac[3], (unsigned char) mac[4], (unsigned char) mac[5]);

    const char* error = nullptr;
    int dnssd_error = 0;
    unsigned char pin_pw = e->password.empty() ? 0 : 2;  // 2 = password authentication
    raop_callbacks_t cbs;
    unsigned short tcp[2] = {0, 0};
    unsigned short udp[3] = {0, 0, 0};

    e->dnssd = dnssd_init(name, (int) strlen(name), mac, MAX_HWADDR_LEN, pin_pw, &dnssd_error);
    if (!e->dnssd) { error = "dnssd_init failed"; goto fail; }

    fill_callbacks(&cbs, e);
    e->raop = raop_init(&cbs);
    if (!e->raop) { error = "raop_init failed"; goto fail; }
    raop_set_log_callback(e->raop, engine_log, nullptr);
    raop_set_log_level(e->raop, LOGGER_INFO);

    // nohold = 1: a new iPhone may take over from one that is already mirroring.
    // keyfile: the engine creates the Ed25519 pairing key on first run and reuses it after.
    if (raop_init2(e->raop, 1, device_id, keyfile)) { error = "raop_init2 failed (pairing key)"; goto fail; }

    // What we tell the sender about the screen. 1080p60 is the S905D3G's comfortable ceiling.
    raop_set_plist(e->raop, "width", width);
    raop_set_plist(e->raop, "height", height);
    raop_set_plist(e->raop, "refreshRate", fps);
    raop_set_plist(e->raop, "maxFPS", fps);

    raop_set_tcp_ports(e->raop, tcp);
    raop_set_udp_ports(e->raop, udp);
    e->port = (unsigned short) port;
    if (raop_start_httpd(e->raop, &e->port) < 0) { error = "could not open the AirPlay port"; goto fail; }
    raop_set_port(e->raop, e->port);
    raop_set_dnssd(e->raop, e->dnssd);  // also hands the engine's public key to dnssd

    if (dnssd_register_raop(e->dnssd, e->port) || dnssd_register_airplay(e->dnssd, e->port)) {
        error = "could not build Bonjour TXT records";
        goto fail;
    }

    LOGI("AirPlay engine listening on port %u as '%s' (%s)", e->port, name, device_id);
    env->ReleaseStringUTFChars(jname, name);
    env->ReleaseStringUTFChars(jkeyfile, keyfile);
    env->ReleaseStringUTFChars(jpassword, password);
    g_engine = e;
    return e->port;

fail:
    LOGE("engine start failed: %s", error);
    env->ReleaseStringUTFChars(jname, name);
    env->ReleaseStringUTFChars(jkeyfile, keyfile);
    env->ReleaseStringUTFChars(jpassword, password);
    destroy_engine(env, e);
    throw_state(env, error);
    return -1;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_gigglycast_nativebridge_AirPlayEngine_nativeStop(JNIEnv* env, jclass) {
    Engine* e;
    {
        std::lock_guard<std::mutex> guard(g_lock);
        e = g_engine;
        g_engine = nullptr;
    }
    // Outside the lock: raop_destroy joins engine threads, which may be inside a callback.
    destroy_engine(env, e);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_github_gigglycast_nativebridge_AirPlayEngine_nativeAirplayTxt(JNIEnv* env, jclass) {
    std::lock_guard<std::mutex> guard(g_lock);
    if (!g_engine) return nullptr;
    int len = 0;
    const char* txt = dnssd_get_airplay_txt(g_engine->dnssd, &len);
    return to_bytes(env, txt, len);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_github_gigglycast_nativebridge_AirPlayEngine_nativeRaopTxt(JNIEnv* env, jclass) {
    std::lock_guard<std::mutex> guard(g_lock);
    if (!g_engine) return nullptr;
    int len = 0;
    const char* txt = dnssd_get_raop_txt(g_engine->dnssd, &len);
    return to_bytes(env, txt, len);
}

/** The engine's clock (ns), the time base of every pts handed to the listener. */
extern "C" JNIEXPORT jlong JNICALL
Java_io_github_gigglycast_nativebridge_AirPlayEngine_nativeNowNs(JNIEnv*, jclass) {
    return (jlong) get_local_time();
}
