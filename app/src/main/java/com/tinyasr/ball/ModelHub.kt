package com.tinyasr.ball

import android.content.Context
import java.io.File
import java.io.IOException
import java.util.zip.GZIPInputStream

/** 运行时需要的模型文件（已解压到应用私有目录）。 */
class ModelPaths(
    val zhPack: File,    // zh.tzf：中文（zh-Hans / zh-Hant）
    val enPack: File,    // en-ru-uk.tzf：英文（同包还含俄语、乌克兰语）
    val lidModel: File,  // tinylid.bin：语种识别
    val vad: File,       // silero_vad.onnx：语音活动检测
)

/**
 * 模型文件管理。APK 里保存的是 .gz 压缩文件；TinyASR 需要读取未压缩的 .tzf，
 * 所以第一次启动时解压到 filesDir（之后直接使用，不再解压）。
 */
object ModelFiles {
    /** assets/tinyasr 下必须存在的文件（由 scripts/fetch_models.sh 下载）。 */
    val ASSETS = listOf("zh.tzf.gz", "en-ru-uk.tzf.gz", "tinylid.bin.gz", "silero_vad.onnx.gz")

    /** 模型或解压格式变化时修改这个版本号，会触发重新解压。 */
    private const val VERSION = "tinyasr-v1"

    fun missingAssets(context: Context): List<String> {
        val names = context.assets.list("tinyasr")?.toSet() ?: emptySet()
        return ASSETS.filter { it !in names }
    }

    /** 给界面看的诊断信息：说明 APK 里实际找到了什么。 */
    fun describeMissing(context: Context): String {
        val found = context.assets.list("tinyasr")?.toList().orEmpty()
        if (found.isEmpty()) return "APK 中没有 assets/tinyasr 目录，构建时没有内置模型"
        val missing = ASSETS.filter { it !in found }
        return "APK 中只找到 ${found.size} 个模型文件，缺少：${missing.joinToString("、")}"
    }

    fun ensure(context: Context): ModelPaths {
        val root = File(context.filesDir, VERSION)
        val done = File(root, ".complete")
        if (!done.exists()) {
            // 清理旧版本的解压结果
            context.filesDir.listFiles { f -> f.isDirectory && f.name.startsWith("tinyasr-") && f.name != VERSION }
                ?.forEach { it.deleteRecursively() }
            root.deleteRecursively()
            root.mkdirs()
            gunzipAsset(context, "tinyasr/zh.tzf.gz", File(root, "zh.tzf"))
            gunzipAsset(context, "tinyasr/en-ru-uk.tzf.gz", File(root, "en-ru-uk.tzf"))
            gunzipAsset(context, "tinyasr/tinylid.bin.gz", File(root, "tinylid.bin"))
            gunzipAsset(context, "tinyasr/silero_vad.onnx.gz", File(root, "silero_vad.onnx"))
            done.writeText(VERSION)
        }
        return ModelPaths(
            zhPack = File(root, "zh.tzf"),
            enPack = File(root, "en-ru-uk.tzf"),
            lidModel = File(root, "tinylid.bin"),
            vad = File(root, "silero_vad.onnx"),
        )
    }

    private fun gunzipAsset(context: Context, asset: String, out: File) {
        val tmp = File(out.parentFile, out.name + ".part")
        context.assets.open(asset).use { raw ->
            GZIPInputStream(raw, 1 shl 16).use { gz ->
                tmp.outputStream().use { gz.copyTo(it, 1 shl 16) }
            }
        }
        if (!tmp.renameTo(out)) throw IOException("无法写入模型文件：${out.name}")
    }
}

/** 已加载的模型：LID 与 VAD 一次加载；两个识别包在第一次用到时再加载。 */
class Models(private val paths: ModelPaths, val lid: TinyLid) {
    private val packs = HashMap<Lang, TinyAsrModel>()

    /** 语言对应的识别包（只在识别线程中访问）。 */
    fun asrFor(lang: Lang): TinyAsrModel = packs.getOrPut(lang) {
        val file = if (lang == Lang.ZH) paths.zhPack else paths.enPack
        TinyAsrModel.load(file.absolutePath, paths.vad.absolutePath)
    }
}

object ModelHub {
    private var cached: Models? = null

    @Synchronized
    fun get(context: Context): Models {
        cached?.let { return it }
        val paths = ModelFiles.ensure(context.applicationContext)
        val lid = TinyLid.load(paths.lidModel.readBytes(), paths.vad.readBytes())
        return Models(paths, lid).also { cached = it }
    }
}
