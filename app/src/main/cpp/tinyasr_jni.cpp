// JNI 桥接：把 Telegram TinyASR（流式语音识别）和 TinyLID（语种识别）的 C 接口暴露给 Kotlin。
//
// 注意：tinyasr / tinylid 的返回字符串只在下一次调用前有效，所以这里立即复制成 Java 字节数组，
// 由 Kotlin 端用 UTF-8 解码（避免 NewStringUTF 对 4 字节字符的兼容性问题）。
#include <jni.h>

#include <cstdint>
#include <cstring>
#include <string>
#include <vector>

extern "C" {
#include "tinyasr.h"
#include "tinylid.h"
}

namespace {

constexpr int32_t kSampleRate = 16000;

void ThrowIllegalState(JNIEnv *env, const char *message) {
    jclass cls = env->FindClass("java/lang/IllegalStateException");
    if (cls != nullptr) {
        env->ThrowNew(cls, message);
        env->DeleteLocalRef(cls);
    }
}

std::string ToStdString(JNIEnv *env, jstring js) {
    if (js == nullptr) return std::string();
    const char *chars = env->GetStringUTFChars(js, nullptr);
    if (chars == nullptr) return std::string();
    std::string out(chars);
    env->ReleaseStringUTFChars(js, chars);
    return out;
}

jbyteArray ToJavaBytes(JNIEnv *env, const char *s) {
    const jsize n = (s != nullptr) ? static_cast<jsize>(std::strlen(s)) : 0;
    jbyteArray arr = env->NewByteArray(n);
    if (arr != nullptr && n > 0) {
        env->SetByteArrayRegion(arr, 0, n, reinterpret_cast<const jbyte *>(s));
    }
    return arr;
}

jfloatArray ToJavaFloats(JNIEnv *env, const float *data, size_t n) {
    jfloatArray arr = env->NewFloatArray(static_cast<jsize>(n));
    if (arr != nullptr && n > 0) {
        env->SetFloatArrayRegion(arr, 0, static_cast<jsize>(n), data);
    }
    return arr;
}

inline tinyasr_models *AsModels(jlong h) { return reinterpret_cast<tinyasr_models *>(h); }
inline tinyasr_session *AsSession(jlong h) { return reinterpret_cast<tinyasr_session *>(h); }
inline TinylidModel *AsLid(jlong h) { return reinterpret_cast<TinylidModel *>(h); }

}  // namespace

extern "C" {

// ---------------- TinyASR：识别包 ----------------

JNIEXPORT jlong JNICALL
Java_com_tinyasr_ball_TinyNative_nativeLoadModels(JNIEnv *env, jobject, jstring asrPath, jstring vadPath) {
    const std::string asr = ToStdString(env, asrPath);
    const std::string vad = ToStdString(env, vadPath);
    char err[512] = {0};
    tinyasr_models *m = tinyasr_load_file(asr.c_str(), vad.c_str(), err, sizeof(err));
    if (m == nullptr) {
        ThrowIllegalState(env, err[0] != '\0' ? err : "tinyasr_load_file failed");
        return 0;
    }
    return reinterpret_cast<jlong>(m);
}

JNIEXPORT void JNICALL
Java_com_tinyasr_ball_TinyNative_nativeFreeModels(JNIEnv *, jobject, jlong models) {
    tinyasr_free(AsModels(models));
}

JNIEXPORT jstring JNICALL
Java_com_tinyasr_ball_TinyNative_nativeLangs(JNIEnv *env, jobject, jlong models) {
    std::string out;
    const uint32_t count = tinyasr_lang_count(AsModels(models));
    for (uint32_t i = 0; i < count; ++i) {
        const char *code = tinyasr_lang(AsModels(models), i);
        if (code == nullptr) continue;
        if (!out.empty()) out.push_back(',');
        out += code;
    }
    return env->NewStringUTF(out.c_str());
}

JNIEXPORT jlong JNICALL
Java_com_tinyasr_ball_TinyNative_nativeSessionNew(JNIEnv *env, jobject, jlong models, jstring lang,
                                                  jint beam, jint lowCpu) {
    const std::string code = ToStdString(env, lang);
    char err[512] = {0};
    tinyasr_session *s = tinyasr_session_new(AsModels(models), code.c_str(), nullptr,
                                             static_cast<uint32_t>(beam), lowCpu, err, sizeof(err));
    if (s == nullptr) {
        ThrowIllegalState(env, err[0] != '\0' ? err : "tinyasr_session_new failed");
        return 0;
    }
    return reinterpret_cast<jlong>(s);
}

JNIEXPORT jbyteArray JNICALL
Java_com_tinyasr_ball_TinyNative_nativeSessionPush(JNIEnv *env, jobject, jlong session, jfloatArray pcm, jint n) {
    jfloat *data = env->GetFloatArrayElements(pcm, nullptr);
    const char *json = tinyasr_session_push(AsSession(session), data, static_cast<size_t>(n));
    jbyteArray out = ToJavaBytes(env, json);
    env->ReleaseFloatArrayElements(pcm, data, JNI_ABORT);
    return out;
}

JNIEXPORT jbyteArray JNICALL
Java_com_tinyasr_ball_TinyNative_nativeSessionFinish(JNIEnv *env, jobject, jlong session) {
    return ToJavaBytes(env, tinyasr_session_finish(AsSession(session)));
}

JNIEXPORT void JNICALL
Java_com_tinyasr_ball_TinyNative_nativeSessionFree(JNIEnv *, jobject, jlong session) {
    tinyasr_session_free(AsSession(session));
}

// ---------------- TinyLID：语种识别 ----------------

JNIEXPORT jlong JNICALL
Java_com_tinyasr_ball_TinyNative_nativeLidLoad(JNIEnv *env, jobject, jbyteArray model) {
    const jsize len = env->GetArrayLength(model);
    jbyte *data = env->GetByteArrayElements(model, nullptr);
    TinylidModel *m = tinylid_load(reinterpret_cast<const uint8_t *>(data), static_cast<size_t>(len));
    env->ReleaseByteArrayElements(model, data, JNI_ABORT);
    if (m == nullptr) {
        ThrowIllegalState(env, "tinylid_load failed: not a valid tinylid model");
        return 0;
    }
    return reinterpret_cast<jlong>(m);
}

JNIEXPORT void JNICALL
Java_com_tinyasr_ball_TinyNative_nativeLidSetVad(JNIEnv *env, jobject, jlong lid, jbyteArray vad) {
    const jsize len = env->GetArrayLength(vad);
    jbyte *data = env->GetByteArrayElements(vad, nullptr);
    const int32_t rc = tinylid_set_vad(AsLid(lid), reinterpret_cast<const uint8_t *>(data), static_cast<size_t>(len));
    env->ReleaseByteArrayElements(vad, data, JNI_ABORT);
    if (rc != 0) {
        ThrowIllegalState(env, "tinylid_set_vad failed: not a silero vad model");
    }
}

JNIEXPORT void JNICALL
Java_com_tinyasr_ball_TinyNative_nativeLidFree(JNIEnv *, jobject, jlong lid) {
    tinylid_free(AsLid(lid));
}

JNIEXPORT jstring JNICALL
Java_com_tinyasr_ball_TinyNative_nativeLidLanguages(JNIEnv *env, jobject, jlong lid) {
    std::string out;
    const uint32_t count = tinylid_num_languages(AsLid(lid));
    for (uint32_t i = 0; i < count; ++i) {
        const char *code = tinylid_language(AsLid(lid), i);
        if (code == nullptr) continue;
        if (!out.empty()) out.push_back(',');
        out += code;
    }
    return env->NewStringUTF(out.c_str());
}

// 只保留语音片段（Silero VAD），音乐、噪声、静音会被去掉。
JNIEXPORT jfloatArray JNICALL
Java_com_tinyasr_ball_TinyNative_nativeLidSpeech(JNIEnv *env, jobject, jlong lid, jfloatArray audio, jint n) {
    if (n <= 0) return ToJavaFloats(env, nullptr, 0);
    jfloat *data = env->GetFloatArrayElements(audio, nullptr);
    std::vector<float> out(static_cast<size_t>(n));
    const int64_t k = tinylid_speech(AsLid(lid), data, static_cast<size_t>(n), out.data());
    env->ReleaseFloatArrayElements(audio, data, JNI_ABORT);
    if (k < 0) {
        ThrowIllegalState(env, "tinylid_speech needs tinylid_set_vad first");
        return nullptr;
    }
    return ToJavaFloats(env, out.data(), static_cast<size_t>(k));
}

// 所有语言的概率（16 kHz 单声道）。
JNIEXPORT jfloatArray JNICALL
Java_com_tinyasr_ball_TinyNative_nativeLidPredict(JNIEnv *env, jobject, jlong lid, jfloatArray audio, jint n) {
    if (n <= 0) {
        ThrowIllegalState(env, "tinylid_predict: empty audio");
        return nullptr;
    }
    const uint32_t count = tinylid_num_languages(AsLid(lid));
    std::vector<float> probs(count, 0.0f);
    jfloat *data = env->GetFloatArrayElements(audio, nullptr);
    const int32_t rc = tinylid_predict(AsLid(lid), data, static_cast<size_t>(n), kSampleRate, /*exact=*/0, probs.data());
    env->ReleaseFloatArrayElements(audio, data, JNI_ABORT);
    if (rc != 0) {
        ThrowIllegalState(env, "tinylid_predict failed");
        return nullptr;
    }
    return ToJavaFloats(env, probs.data(), count);
}

// 只保留候选语言（如 "zh,en"），其余语言的概率归入 other。
JNIEXPORT jfloatArray JNICALL
Java_com_tinyasr_ball_TinyNative_nativeLidRestrict(JNIEnv *env, jobject, jlong lid, jfloatArray probs,
                                                   jstring langs) {
    const uint32_t count = tinylid_num_languages(AsLid(lid));
    if (static_cast<uint32_t>(env->GetArrayLength(probs)) < count) {
        ThrowIllegalState(env, "tinylid_restrict: probs too short");
        return nullptr;
    }
    std::vector<float> in(count, 0.0f);
    std::vector<float> out(count, 0.0f);
    env->GetFloatArrayRegion(probs, 0, static_cast<jsize>(count), in.data());
    const std::string codes = ToStdString(env, langs);
    const int32_t rc = tinylid_restrict(AsLid(lid), in.data(), codes.c_str(), out.data());
    if (rc != 0) {
        ThrowIllegalState(env, "tinylid_restrict failed");
        return nullptr;
    }
    return ToJavaFloats(env, out.data(), count);
}

}  // extern "C"
