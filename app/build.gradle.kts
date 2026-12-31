import java.net.URL

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 可选签名：设置 RELEASE_STORE_FILE 等环境变量时使用正式密钥，否则使用 debug 密钥签名（可直接安装）
val releaseStoreFile: String? = System.getenv("RELEASE_STORE_FILE")?.takeIf { it.isNotBlank() }

android {
    namespace = "com.tinyasr.ball"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.tinyasr.ball"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "1.0.2"

        // 只支持 ARM64 真机（TinyASR 原生库只编译了 arm64-v8a）
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = System.getenv("RELEASE_STORE_PASSWORD")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        abortOnError = false
    }
}

// Kotlin 与 Java 统一使用 JDK 17 工具链
kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.2")
    implementation("androidx.documentfile:documentfile:1.0.1")
}

// ---------------- TinyASR 模型与原生库 ----------------
// 构建前自动把模型补齐到 assets（已存在且非空的文件会跳过），不依赖 CI 缓存或手动运行脚本。
val hfModelRef: String = System.getenv("HF_MODEL_REF") ?: "0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239"
val tinyAsrModelFiles = listOf("zh.tzf.gz", "en-ru-uk.tzf.gz", "tinylid.bin.gz", "silero_vad.onnx.gz")
val tinyAsrAssets = file("src/main/assets/tinyasr")
val tinyAsrModelRefStamp = file("$buildDir/tinyasr-model-ref.txt")

val fetchTinyAsrModels by tasks.registering {
    group = "tinyasr"
    description = "从 Hugging Face 下载 TinyASR 模型到 assets（已存在且非空的文件跳过）"
    doLast {
        tinyAsrAssets.mkdirs()
        val sameRef = tinyAsrModelRefStamp.isFile && tinyAsrModelRefStamp.readText().trim() == hfModelRef
        for (name in tinyAsrModelFiles) {
            val out = File(tinyAsrAssets, name)
            if (sameRef && out.isFile && out.length() > 0L) continue
            logger.lifecycle("下载模型 $name ...")
            val tmp = File(tinyAsrAssets, "$name.part")
            URL("https://huggingface.co/TelegramMessenger/TinyASR/resolve/$hfModelRef/models/$name")
                .openStream()
                .use { input -> tmp.outputStream().use { input.copyTo(it) } }
            if (!tmp.renameTo(out)) throw GradleException("无法写入模型文件：$name")
        }
        tinyAsrModelRefStamp.parentFile.mkdirs()
        tinyAsrModelRefStamp.writeText(hfModelRef)
    }
}

val checkTinyAsrNative by tasks.registering {
    group = "tinyasr"
    description = "检查 ARM64 原生库是否已编译"
    doLast {
        val so = file("src/main/jniLibs/arm64-v8a/libtinyasr_jni.so")
        if (!so.isFile) {
            throw GradleException(
                "缺少 libtinyasr_jni.so：请先运行 scripts/build_native.sh（需要 ANDROID_NDK 和 Rust），或使用 GitHub Actions 构建。"
            )
        }
    }
}

tasks.matching { it.name.matches(Regex("merge.*Assets")) }.configureEach {
    dependsOn(fetchTinyAsrModels)
}
tasks.matching { it.name.matches(Regex("merge.*JniLibFolders")) }.configureEach {
    dependsOn(checkTinyAsrNative)
}
