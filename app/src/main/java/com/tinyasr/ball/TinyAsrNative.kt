package com.tinyasr.ball

import org.json.JSONArray

/**
 * JNI 入口，实现位于 app/src/main/cpp/tinyasr_jni.cpp。
 * 这是 object，因此 external 方法是普通实例方法（JNI 签名中第二个参数是 jobject）。
 */
object TinyNative {
    init {
        System.loadLibrary("tinyasr_jni")
    }

    // TinyASR 识别包
    external fun nativeLoadModels(asrPath: String, vadPath: String): Long
    external fun nativeFreeModels(models: Long)
    external fun nativeLangs(models: Long): String
    external fun nativeSessionNew(models: Long, lang: String, beam: Int, lowCpu: Int): Long
    external fun nativeSessionPush(session: Long, pcm: FloatArray, n: Int): ByteArray
    external fun nativeSessionFinish(session: Long): ByteArray
    external fun nativeSessionFree(session: Long)

    // TinyLID 语种识别
    external fun nativeLidLoad(model: ByteArray): Long
    external fun nativeLidSetVad(lid: Long, vad: ByteArray)
    external fun nativeLidFree(lid: Long)
    external fun nativeLidLanguages(lid: Long): String
    external fun nativeLidSpeech(lid: Long, audio: FloatArray, n: Int): FloatArray
    external fun nativeLidPredict(lid: Long, audio: FloatArray, n: Int): FloatArray
    external fun nativeLidRestrict(lid: Long, probs: FloatArray, langs: String): FloatArray
}

/** 一个 TinyASR 识别包（zh.tzf 或 en-ru-uk.tzf）。 */
class TinyAsrModel private constructor(private val handle: Long) {

    /** 包内的语言代码，例如 zh-Hans、zh-Hant、en、ru、uk。 */
    val languages: List<String> = TinyNative.nativeLangs(handle).split(',').filter { it.isNotEmpty() }

    /**
     * 新建一次识别会话。一次会话只能使用一种语言。
     * beam = 0 使用默认值（句末与收尾时的全上下文解码）；lowCpu = 1 让句中的实时刷新用贪心解码，更省电。
     */
    fun newSession(lang: String): TinyAsrSession =
        TinyAsrSession(TinyNative.nativeSessionNew(handle, lang, 0, 1))

    companion object {
        fun load(asrPath: String, vadPath: String): TinyAsrModel =
            TinyAsrModel(TinyNative.nativeLoadModels(asrPath, vadPath))
    }
}

/** 一次流式识别会话。不是线程安全的，只能在识别线程中使用。 */
class TinyAsrSession internal constructor(private var handle: Long) : AutoCloseable {

    /** 推入音频（16 kHz 单声道 float，取值范围 -1..1），返回这段时间产生的事件。 */
    fun push(pcm: FloatArray, n: Int): List<TinyEvent> =
        parseTinyEvents(TinyNative.nativeSessionPush(handle, pcm, n))

    /** 录音结束：输出还没提交的最后几个词。 */
    fun finish(): List<TinyEvent> = parseTinyEvents(TinyNative.nativeSessionFinish(handle))

    override fun close() {
        if (handle != 0L) {
            TinyNative.nativeSessionFree(handle)
            handle = 0L
        }
    }
}

/** TinyLID 语种识别器。 */
class TinyLid private constructor(private val handle: Long) {

    /** 模型支持的全部语言代码（如 zh、en、yue、other……）。 */
    val languages: List<String> = TinyNative.nativeLidLanguages(handle).split(',').filter { it.isNotEmpty() }

    /** 只保留语音部分（Silero VAD）。返回空数组表示没有语音。 */
    fun speech(audio: FloatArray, n: Int): FloatArray = TinyNative.nativeLidSpeech(handle, audio, n)

    /** 所有语言的概率。 */
    fun predict(audio: FloatArray): FloatArray = TinyNative.nativeLidPredict(handle, audio, audio.size)

    /** 只在候选语言（如 "zh,en"）之间重新分配概率，其余归入 other，结果和为 1。 */
    fun restrict(probs: FloatArray, langs: String): FloatArray = TinyNative.nativeLidRestrict(handle, probs, langs)

    companion object {
        fun load(model: ByteArray, vad: ByteArray): TinyLid {
            val h = TinyNative.nativeLidLoad(model)
            TinyNative.nativeLidSetVad(h, vad)
            return TinyLid(h)
        }
    }
}

/** 识别事件：commit（已确定的词，之后不再改变）和 partial（尚未确定的词，每次整体替换）。 */
sealed class TinyEvent {
    data class Commit(val words: List<Word>) : TinyEvent()
    data class Partial(val open: List<Word>, val tail: List<Word>) : TinyEvent()
    object Other : TinyEvent()
}

/** 一个词。join = true 表示它前面不加空格（中文字符、日文等）。 */
data class Word(val text: String, val join: Boolean)

/** 解析 tinyasr 返回的 JSON 数组。 */
fun parseTinyEvents(bytes: ByteArray): List<TinyEvent> {
    if (bytes.isEmpty()) return emptyList()
    val array = JSONArray(String(bytes, Charsets.UTF_8))
    return (0 until array.length()).map { i ->
        val o = array.getJSONObject(i)
        when (o.optString("type")) {
            "commit" -> TinyEvent.Commit(parseWords(o.optJSONArray("words")))
            "partial" -> TinyEvent.Partial(parseWords(o.optJSONArray("open")), parseWords(o.optJSONArray("tail")))
            else -> TinyEvent.Other   // replace（需要 tinypar）、eou（端点诊断）等，这里不使用
        }
    }
}

private fun parseWords(array: JSONArray?): List<Word> {
    if (array == null) return emptyList()
    return (0 until array.length()).map { j ->
        val w = array.getJSONObject(j)
        Word(w.optString("text"), w.optBoolean("join", false))
    }
}
