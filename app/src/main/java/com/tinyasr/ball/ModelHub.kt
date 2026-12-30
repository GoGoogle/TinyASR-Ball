package com.tinyasr.ball

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.IOException
import java.util.zip.GZIPInputStream

/** Runtime model files, stored uncompressed in the app-private directory. */
class ModelPaths(
    val zhPack: File,
    val enPack: File,
    val lidModel: File,
    val vad: File,
)

object ModelFiles {
    private const val VERSION = "tinyasr-v2"
    private const val IMPORT_DIR = "custom-tinyasr"
    private val MODEL_NAMES = listOf("zh.tzf", "en-ru-uk.tzf", "tinylid.bin", "silero_vad.onnx")

    /** Assets may be shipped either as raw files or as gzip files. */
    fun missingAssets(context: Context): List<String> {
        val names = context.assets.list("tinyasr")?.toSet() ?: emptySet()
        return MODEL_NAMES.filter { it !in names && "$it.gz" !in names }
    }

    fun describeMissing(context: Context): String {
        val found = context.assets.list("tinyasr")?.toList().orEmpty()
        if (found.isEmpty()) return "APK 中没有 assets/tinyasr 目录，构建时没有内置模型"
        val missing = missingAssets(context)
        return if (missing.isEmpty()) "内置模型文件完整" else "内置模型缺少：${missing.joinToString("、")}"
    }

    fun importFolder(context: Context, treeUri: Uri): String {
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IOException("无法读取所选文件夹")
        val incoming = File(context.filesDir, "$IMPORT_DIR.part")
        val target = File(context.filesDir, IMPORT_DIR)
        incoming.deleteRecursively()
        if (!incoming.mkdirs()) throw IOException("无法创建模型目录")
        try {
            for (name in MODEL_NAMES) {
                val source = root.findFile(name) ?: root.findFile("$name.gz")
                    ?: throw IOException("所选目录缺少 $name（或 $name.gz）")
                val output = File(incoming, name)
                context.contentResolver.openInputStream(source.uri)?.use { raw ->
                    if (source.name?.endsWith(".gz", true) == true) {
                        GZIPInputStream(raw, 64 * 1024).use { input ->
                            output.outputStream().use { input.copyTo(it, 64 * 1024) }
                        }
                    } else {
                        raw.use { input -> output.outputStream().use { input.copyTo(it, 64 * 1024) } }
                    }
                } ?: throw IOException("无法读取模型文件：$name")
                if (!output.isFile || output.length() == 0L) throw IOException("模型文件为空：$name")
            }
            // TZF model packs have a TZF header; reject common wrong-file selections early.
            listOf("zh.tzf", "en-ru-uk.tzf").forEach { name ->
                val header = ByteArray(3)
                File(incoming, name).inputStream().use { it.read(header) }
                if (!header.contentEquals("TZF".toByteArray(Charsets.US_ASCII))) {
                    throw IOException("$name 文件格式不正确（文件头不是 TZF）")
                }
            }
            val backup = File(context.filesDir, "$IMPORT_DIR.old")
            backup.deleteRecursively()
            if (target.exists() && !target.renameTo(backup)) throw IOException("无法替换旧模型")
            if (!incoming.renameTo(target)) {
                backup.renameTo(target)
                throw IOException("无法保存新模型")
            }
            backup.deleteRecursively()
            return "本地模型导入成功，下一次识别时生效。"
        } catch (e: Exception) {
            incoming.deleteRecursively()
            throw e
        }
    }

    fun hasImported(context: Context): Boolean {
        val dir = File(context.filesDir, IMPORT_DIR)
        return MODEL_NAMES.all { File(dir, it).isFile && File(dir, it).length() > 0L }
    }

    fun clearImported(context: Context) {
        File(context.filesDir, IMPORT_DIR).deleteRecursively()
        ModelHub.reload()
    }

    fun ensure(context: Context): ModelPaths {
        if (hasImported(context)) {
            val dir = File(context.filesDir, IMPORT_DIR)
            return paths(dir)
        }
        val root = File(context.filesDir, VERSION)
        val required = MODEL_NAMES.map { File(root, it) }
        if (!File(root, ".complete").exists() || required.any { !it.isFile || it.length() == 0L }) {
            root.deleteRecursively()
            if (!root.mkdirs()) throw IOException("无法创建内置模型目录")
            for (name in MODEL_NAMES) copyAssetModel(context, name, File(root, name))
            File(root, ".complete").writeText(VERSION)
        }
        return paths(root)
    }

    private fun paths(dir: File) = ModelPaths(
        File(dir, "zh.tzf"), File(dir, "en-ru-uk.tzf"),
        File(dir, "tinylid.bin"), File(dir, "silero_vad.onnx"),
    )

    private fun copyAssetModel(context: Context, name: String, out: File) {
        val names = context.assets.list("tinyasr")?.toSet() ?: emptySet()
        val compressed = "$name.gz"
        val asset = when {
            name in names -> "tinyasr/$name"
            compressed in names -> "tinyasr/$compressed"
            else -> throw IOException("APK 缺少模型文件：$name 或 $compressed")
        }
        val tmp = File(out.parentFile, out.name + ".part")
        context.assets.open(asset).use { raw ->
            if (asset.endsWith(".gz")) {
                GZIPInputStream(raw, 64 * 1024).use { input -> tmp.outputStream().use { input.copyTo(it, 64 * 1024) } }
            } else {
                tmp.outputStream().use { raw.copyTo(it, 64 * 1024) }
            }
        }
        if (!tmp.renameTo(out)) throw IOException("无法写入模型文件：${out.name}")
    }
}

class Models(private val paths: ModelPaths, val lid: TinyLid) {
    private val packs = HashMap<Lang, TinyAsrModel>()
    fun asrFor(lang: Lang): TinyAsrModel = packs.getOrPut(lang) {
        val file = if (lang == Lang.ZH) paths.zhPack else paths.enPack
        TinyAsrModel.load(file.absolutePath, paths.vad.absolutePath)
    }
}

object ModelHub {
    @Volatile private var cached: Models? = null

    @Synchronized fun reload() { cached = null }

    @Synchronized fun get(context: Context): Models {
        cached?.let { return it }
        val paths = ModelFiles.ensure(context.applicationContext)
        val lid = TinyLid.load(paths.lidModel.readBytes(), paths.vad.readBytes())
        return Models(paths, lid).also { cached = it }
    }
}
