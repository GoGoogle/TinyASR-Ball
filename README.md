# TinyASR识别球

本地离线语音识别的 Android 悬浮球输入工具。在任意应用的文字输入框旁点击悬浮球，说话即可把识别文字直接写入输入框。

识别引擎是 Telegram 开源的 **[TinyASR](https://huggingface.co/TelegramMessenger/TinyASR)**（运行库：[dkaraush/tinyasr](https://github.com/dkaraush/tinyasr)），语种判断使用同一项目的 **TinyLID**。

- **纯离线**：模型内置在 APK 中，识别过程不联网。
- **中英自动识别**：TinyLID 比较中文与英文的概率，选择对应的识别包（zh 或 en-ru-uk）。
- **优先级可配置**：默认中文优先。两种语言概率接近，或语音太短、判断不出时，使用优先语言。
- **边说边出字**：临时文字实时显示在输入框中；TinyASR 确定的词会固定下来，不再改变。
- **不影响输入法**：悬浮球不抢输入框焦点，文字通过无障碍接口写入，不切换、不修改你正在使用的输入法。
- **目标平台**：Android 8.0+（API 26+），仅 ARM64（arm64-v8a）真机。

## 一、使用方法

1. 安装 APK，打开“TinyASR识别球”。应用会依次请求：
   - **麦克风**：系统弹窗，点击“允许”。
   - **显示在其他应用上层**：跳转到设置页，开启权限。
   - **无障碍服务**：跳转到无障碍设置，开启“TinyASR识别球”。
2. 三项都显示 ✅ 后，打开任意应用，点击一个文字输入框。
3. 输入框旁出现蓝色悬浮球。点击开始说话（球变红，并显示当前语种“中”或“EN”），再点击一次结束。
4. 悬浮球可以拖动。切换到另一个输入框时，它会自动贴到新输入框旁边。

首次启动需要把模型从 APK 解压到应用目录，约需几十秒，期间悬浮球为橙色。

## 二、权限说明

| 权限 | 用途 | 未授权时 |
|---|---|---|
| 麦克风 `RECORD_AUDIO` | 录音，全程在本机处理 | 启动时自动请求；点击悬浮球时也会拉起应用请求 |
| 显示在其他应用上层 `SYSTEM_ALERT_WINDOW` | 显示悬浮球 | 启动时自动打开设置页 |
| 无障碍服务 `BIND_ACCESSIBILITY_SERVICE` | 获取输入框位置，写入识别文字 | 启动时自动打开无障碍设置页 |
| 通知（Android 13+） | 前台服务通知，可从通知栏停止识别 | 启动时请求，拒绝不影响识别 |

> **侧载 APK 的常见问题**：Android 13 及以上会限制非应用商店安装的 APK 开启无障碍服务。如果开关提示“受限制的设置”，请进入 设置 → 应用 → TinyASR识别球 → 右上角菜单 → **允许受限制的设置**，然后再开启无障碍服务。应用首页也有这个按钮。

## 三、工作原理

```
点击悬浮球
   │
   ▼
无障碍服务读取当前输入框（光标前后的原有文字、光标位置）
   │
   ▼
前台服务 AsrService：麦克风 16 kHz 录音
   │
   ├─ 缓存音频，每 0.5 秒用 TinyLID 判断语种
   │     · Silero VAD 取出语音片段（至少 1 秒）
   │     · 计算 zh / en / 其它语言的概率
   │     · LanguageChooser：按优先语言裁决
   │
   ▼
对应语言的 TinyASR 会话（zh-Hans 或 en）
   │
   ├─ partial（临时词）→ 实时替换输入框中尚未确定的文字
   └─ commit（确定词）  → 追加到输入框，不再改变
```

关键源码：

- `app/src/main/cpp/tinyasr_jni.cpp`：JNI 桥接，调用 `tinyasr.h` / `tinylid.h`
- `TinyAsrNative.kt`：Kotlin 包装类与事件解析
- `LanguageChooser.kt`：中英语种裁决（优先级）
- `AsrEngine.kt`：录音、语种判断、流式识别（后台线程）
- `TextInjector.kt`：通过 `ACTION_SET_TEXT` 写入输入框
- `BallOverlay.kt`：悬浮球（`TYPE_APPLICATION_OVERLAY` + `FLAG_NOT_FOCUSABLE`）
- `TinyAsrAccessibilityService.kt`：焦点监听、悬浮球定位、事件分发
- `ModelHub.kt`：模型解压与加载

## 四、GitHub 自动构建

### 1. 上传代码

解压 ZIP 后，把全部文件推送到你的 GitHub 仓库。

### 2. 手动触发构建

进入 **Actions → Build TinyASR Ball APK → Run workflow**，可选项：

- `tinyasr_ref`：TinyASR 源码提交，默认固定为已验证的提交（同时用于下载对应模型）。
- `publish_release`：是否创建 GitHub Release（默认否）。
- `release_tag`：Release 标签名，留空则自动生成。

构建流程：

1. 安装 JDK 17。
2. 安装 Android SDK 组件：`platforms;android-35`、`build-tools;35.0.0`、`ndk;26.3.11579264`、`cmake;3.22.1`。
3. 安装 Rust，添加 `aarch64-linux-android` 目标。
4. 若原生库不存在（缓存未命中），运行 `scripts/build_native.sh`：用 Rust 交叉编译 TinyASR 运行库（`--features c-api`），再用 CMake 编译 JNI 桥接库 `libtinyasr_jni.so`。
5. 运行 `scripts/fetch_models.sh`：下载 4 个模型文件到 assets（已存在且有效的文件会跳过），并用 `gzip -t` 校验。
6. Gradle 8.9 打包 Release APK（Java 与 Kotlin 统一为 JVM 17）。
7. **检查 APK 内容**：确认 `assets/tinyasr/` 下 4 个模型文件和 `lib/arm64-v8a/libtinyasr_jni.so` 都在。缺任何一个，构建直接失败，并在日志里写明缺的是哪个文件。
8. 上传带本次运行编号的 Artifact，APK 文件名按 Gradle 的 `versionName` 生成，例如 `TinyASR-Ball-1.0.1.apk`。

### 3. 发布 Release

- 推送 `v*` 标签（例如 `git tag v1.0.1 && git push origin v1.0.1`）会自动创建 Release 并附带 APK。
- 或在手动触发时勾选 `publish_release`。

### 4. 正式签名（可选）

默认使用 debug 密钥签名，APK 可以直接安装。如果希望以后升级时签名一致，可以生成密钥并在仓库 Settings → Secrets 中配置：

| Secret | 内容 |
|---|---|
| `KEYSTORE_BASE64` | `base64 -w0 release.jks` 的输出 |
| `KEYSTORE_PASSWORD` | 密钥库密码 |
| `KEY_ALIAS` | 密钥别名 |
| `KEY_PASSWORD` | 密钥密码 |

生成密钥示例：`keytool -genkeypair -v -keystore release.jks -alias tinyasr -keyalg RSA -keysize 2048 -validity 10000`

## 五、模型与授权

| 用途 | 文件（TinyASR 仓库 `models/`） | 说明 |
|---|---|---|
| 中文识别 | `zh.tzf.gz`（约 37 MB） | 包含 zh-Hans、zh-Hant，本应用使用 zh-Hans |
| 英文识别 | `en-ru-uk.tzf.gz`（约 33 MB） | 英文、俄语、乌克兰语 |
| 语种判断 | `tinylid.bin.gz`（约 4 MB） | TinyLID，78 种语言 |
| 语音检测 | `silero_vad.onnx.gz`（约 2 MB） | Silero VAD（MIT） |

模型由 `scripts/fetch_models.sh` 下载到 `app/src/main/assets/tinyasr/`，首次启动时解压到应用私有目录（TinyASR 需要读取未压缩的 `.tzf` 文件）。

**授权注意**：TinyASR 库与模型采用 **GPL-3.0-or-later** 许可，并附加了面向应用商店的例外条款（见上游 LICENSE-EXCEPTION.md）。分发包含这些组件的应用时，需要按 GPL 要求开放应用源码。本仓库应当以 GPL-3.0 兼容的许可证公开，并保留上游的版权与许可声明。模型训练数据主要来自 YODAS v3（CC BY 3.0）。

## 六、本地编译（可选）

需要 Linux 或 macOS，JDK 17，Android SDK（API 35、Build Tools 35.0.0），NDK 26.3.11579264，CMake 3.22.1，以及 Rust（含 `aarch64-linux-android` 目标）。

```bash
export ANDROID_NDK=$ANDROID_SDK_ROOT/ndk/26.3.11579264
bash scripts/build_native.sh     # 编译 libtinyasr.a 与 libtinyasr_jni.so（只需一次）
gradle :app:assembleRelease      # 构建前会自动下载缺失的模型
```

模型下载已集成到 Gradle 构建中（任务 `fetchTinyAsrModels`，文件已存在则跳过）。原生库没有编译时，构建会失败并提示运行 `scripts/build_native.sh`，这样不会生成一个缺少识别能力的 APK。

## 七、常见问题

- **点击输入框后没有悬浮球**：确认三项权限都已授权，并且“启用悬浮球”开关已打开。部分全屏游戏或特殊窗口不会显示。
- **提示“当前应用不支持写入文字”**：该应用的输入控件不支持无障碍写入（部分自绘输入框、游戏内输入框）。
- **识别中手动修改了输入框**：为避免覆盖你的输入，识别会自动停止，重新点击悬浮球即可继续。
- **提示“缺少模型”**：说明 APK 中没有内置模型。常见原因是构建时没有下载模型（本地编译没有运行脚本，或 CI 日志里 “检查 APK 内容” 步骤失败）。主界面会列出 APK 中实际找到了哪些文件。
- **首次启动慢**：需要解压模型并加载；之后模型常驻内存，启动快很多。
- **识别不准**：这是一个小模型，安静环境、离麦克风近、语速适中效果最好。

## 八、已知限制

- 一次点击只判断一次语种。同一次识别中途切换语言，不会自动切换模型。
- 临时文字是普通文字，没有输入法的“组合态”下划线。
- 悬浮球可能遮住软键盘上的按键，可以拖动到其它位置。
- 部分应用（某些 WebView、Flutter 自绘输入框）对无障碍写入支持不完整。
- 当前版本没有启用标点与段落的后处理（tinypar），段落不会自动分行。

## 许可

本项目的组件包括 TinyASR（GPL-3.0-or-later）、Silero VAD（MIT）等，详见上文“模型与授权”。


## 手动导入 / 更新本地模型

应用设置页的「四、模型」区域新增了「选择本地模型文件夹」功能。将同一版本的以下四个模型文件放在一个目录中，然后选择该目录：

- `zh.tzf`（也接受 `zh.tzf.gz`）
- `en-ru-uk.tzf`（也接受 `en-ru-uk.tzf.gz`）
- `tinylid.bin`（也接受 `tinylid.bin.gz`）
- `silero_vad.onnx`（也接受 `silero_vad.onnx.gz`）

应用会将模型复制到自身私有目录并优先使用导入版本，原始文件不会被修改。导入前会检查文件完整性及 TZF 模型头。更新模型时重新选择包含新模型的目录即可；点击「恢复使用内置模型」可切回 APK 内置版本。模型在下一次启动识别时生效。请使用与当前 TinyASR 原生运行库兼容的模型文件版本。

GitHub Actions 的模型校验现同时接受原始模型文件和 `.gz` 压缩模型文件，避免仅因 APK 内模型条目采用不同文件名形式而误报缺失。


## 1.0.1 更新

- 悬浮球首次显示时默认位于屏幕水平居中位置。
- 用户拖动悬浮球后自动保存坐标，下次显示时恢复；屏幕尺寸变化时自动限制在可见范围内。
- 设置页新增静音自动停止选项，默认 10 秒，可选关闭、5、10、15、30 秒；使用 TinyLID/Silero VAD 判断语音活动。
- 长按悬浮球可直接打开设置界面。
- Android 版本号更新为 versionCode 2、versionName 1.0.1；GitHub Actions 输出文件名为 `TinyASR-Ball-1.0.1.apk`，后续发布需同步递增 versionCode 和 versionName。
