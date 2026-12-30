package com.tinyasr.ball

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock

private const val SAMPLE_RATE = 16000
private const val CHUNK = 1600                 // 每次读取 100 ms 音频
private const val DETECT_STEP = 8000           // 语种未定时，每 0.5 s 尝试一次判断
private const val MIN_SPEECH_FOR_LID = 16000   // 至少 1 s 语音才做语种判断
private const val MAX_PENDING = 16000 * 5      // 判断前最多缓存 5 s 音频
private const val MIN_FLUSH = 4800             // 停止时至少 0.3 s 语音才补识别

/**
 * 语言。asrCode 是 TinyASR 包里的语言代码；
 * 中文使用 zh-Hans（简体），TinyASR 的 zh 包同时含 zh-Hans 与 zh-Hant。
 */
enum class Lang(val label: String, val asrCode: String) {
    ZH("中", "zh-Hans"),
    EN("EN", "en");

    companion object {
        fun fromCode(code: String): Lang = if (code == "en") EN else ZH
    }
}

/** 识别引擎向外发出的事件。text 都是可以直接写入输入框的文字片段。 */
sealed class AsrEvent {
    object Loading : AsrEvent()
    object Listening : AsrEvent()
    /** 临时文字：当前尚未确定的内容，每次整体替换。 */
    data class Partial(val text: String, val lang: Lang) : AsrEvent()
    /** 稳定文字：已确定的内容，追加到输入框后不再改变。 */
    data class Commit(val text: String, val lang: Lang) : AsrEvent()
    data class Error(val message: String) : AsrEvent()
    object Finished : AsrEvent()
}

/**
 * 纯离线识别流水线（后台线程）：
 *  1. 缓存录音，每 0.5 秒用 TinyLID 判断语种（语音不足 1 秒时继续等待）；
 *  2. 语种确定后创建对应语言的 TinyASR 会话，之后每 100 ms 推入音频；
 *  3. TinyASR 的事件分两类：commit（稳定词）追加到输入框，partial（临时词）实时替换；
 *  4. 停止时输出尚未确定的最后一段。
 */
class AsrEngine(
    private val appContext: Context,
    private val priority: Lang,
    private val emit: (AsrEvent) -> Unit,
) {
    @Volatile
    private var running = false

    fun start() {
        running = true
        Thread(::loop, "tinyasr-engine").start()
    }

    /** 请求停止。引擎会输出最后一段稳定文字，然后发出 Finished。 */
    fun stop() {
        running = false
    }

    private fun loop() {
        var recorder: AudioRecord? = null
        var models: Models? = null
        var session: TinyAsrSession? = null
        var lang = priority
        val pending = GrowBuffer()
        val committed = StringBuilder()
        var lastPartial = ""
        val silenceTimeoutMs = Prefs.silenceTimeout(appContext) * 1000L
        var lastSpeechAt = 0L
        val vadWindow = GrowBuffer()
        var vadSinceCheck = 0

        // 把 TinyASR 事件转换为界面事件。词之间的空格由 join 标记决定。
        fun handle(events: List<TinyEvent>) {
            for (ev in events) {
                when (ev) {
                    is TinyEvent.Commit -> {
                        val text = renderWords(ev.words, committed.isNotEmpty())
                        committed.append(text)
                        lastPartial = ""
                        emit(AsrEvent.Commit(text, lang))
                    }
                    is TinyEvent.Partial -> {
                        val text = renderWords(ev.open + ev.tail, committed.isNotEmpty())
                        if (text != lastPartial) {
                            lastPartial = text
                            emit(AsrEvent.Partial(text, lang))
                        }
                    }
                    TinyEvent.Other -> Unit
                }
            }
        }

        try {
            emit(AsrEvent.Loading)
            val m = ModelHub.get(appContext)
            models = m

            val rec = createRecorder() ?: throw IllegalStateException("无法打开麦克风")
            recorder = rec
            rec.startRecording()
            lastSpeechAt = SystemClock.elapsedRealtime()
            emit(AsrEvent.Listening)

            val raw = ShortArray(CHUNK)
            val pcm = FloatArray(CHUNK)
            var sinceDetect = 0

            while (running) {
                val n = rec.read(raw, 0, CHUNK)
                if (n < 0) throw IllegalStateException("录音中断（错误码 $n）")
                if (n == 0) continue
                for (i in 0 until n) pcm[i] = raw[i] / 32768f

                if (silenceTimeoutMs > 0) {
                    vadWindow.append(pcm, n)
                    if (vadWindow.size > SAMPLE_RATE) vadWindow.keepLast(SAMPLE_RATE)
                    vadSinceCheck += n
                    if (vadSinceCheck >= SAMPLE_RATE / 2 && vadWindow.size >= SAMPLE_RATE / 2) {
                        vadSinceCheck = 0
                        if (m.lid.speech(vadWindow.toArray(), vadWindow.size).isNotEmpty()) {
                            lastSpeechAt = SystemClock.elapsedRealtime()
                        } else if (SystemClock.elapsedRealtime() - lastSpeechAt >= silenceTimeoutMs) {
                            running = false
                            break
                        }
                    }
                }

                val current = session
                if (current != null) {
                    handle(current.push(pcm.copyOf(n), n))
                    continue
                }

                // 语种尚未确定：缓存音频，定期用 TinyLID 判断
                pending.append(pcm, n)
                if (pending.size > MAX_PENDING) pending.keepLast(MAX_PENDING)
                sinceDetect += n
                if (sinceDetect < DETECT_STEP) continue
                sinceDetect = 0

                val chosen = chooseLanguage(m, pending.toArray(), priority, force = false) ?: continue
                lang = chosen
                val created = m.asrFor(chosen).newSession(chosen.asrCode)
                session = created
                // 把缓存的音频（包含语音开始前的部分）一次性送入会话
                handle(created.push(pending.toArray(), pending.size))
                pending.clear()
            }
        } catch (t: Throwable) {
            emit(AsrEvent.Error(t.message ?: "语音识别出错"))
        } finally {
            recorder?.let {
                runCatching { it.stop() }
                it.release()
            }
            runCatching {
                val m = models
                if (m != null) {
                    // 停止时语种还没定（说话很短）：用优先语言补识别
                    if (session == null && pending.size >= MIN_FLUSH) {
                        val chosen = chooseLanguage(m, pending.toArray(), priority, force = true) ?: priority
                        lang = chosen
                        val created = m.asrFor(chosen).newSession(chosen.asrCode)
                        session = created
                        handle(created.push(pending.toArray(), pending.size))
                    }
                    session?.let { handle(it.finish()) }
                }
            }
            session?.close()
            emit(AsrEvent.Finished)
        }
    }

    /** TinyLID：只用语音片段判断语种；语音不够时返回 null（force = true 时不再等待）。 */
    private fun chooseLanguage(m: Models, audio: FloatArray, priority: Lang, force: Boolean): Lang? {
        val speech = m.lid.speech(audio, audio.size)
        if (speech.isEmpty()) return null
        if (speech.size < MIN_SPEECH_FOR_LID && !force) return null

        val probs = m.lid.predict(speech)
        val restricted = m.lid.restrict(probs, "zh,en")
        val langs = m.lid.languages

        fun prob(code: String): Float {
            val i = langs.indexOf(code)
            return if (i >= 0 && i < restricted.size) restricted[i] else 0f
        }
        return LanguageChooser.choose(prob("zh"), prob("en"), prob("other"), priority)
    }

    /**
     * 把一组词拼成文字。join = true 的词前面不加空格（中文）；
     * hasPrefix 表示前面已经有文字，此时第一个需要空格的词也要加空格。
     */
    private fun renderWords(words: List<Word>, hasPrefix: Boolean): String {
        val sb = StringBuilder()
        for (w in words) {
            if (w.text.isEmpty()) continue
            if (!w.join && (sb.isNotEmpty() || hasPrefix)) sb.append(' ')
            sb.append(w.text)
        }
        return sb.toString()
    }

    @SuppressLint("MissingPermission")
    private fun createRecorder(): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) return null
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuf, SAMPLE_RATE * 2),
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return null
        }
        return rec
    }
}

/** 可增长的 PCM 缓冲区，用于语种判断前缓存音频。 */
private class GrowBuffer {
    private var data = FloatArray(SAMPLE_RATE * 4)
    var size = 0
        private set

    fun append(src: FloatArray, n: Int) {
        if (size + n > data.size) data = data.copyOf(maxOf(data.size * 2, size + n))
        System.arraycopy(src, 0, data, size, n)
        size += n
    }

    fun keepLast(n: Int) {
        if (size <= n) return
        System.arraycopy(data, size - n, data, 0, n)
        size = n
    }

    fun toArray(): FloatArray = data.copyOf(size)

    fun clear() {
        size = 0
    }
}
