# TinyASR识别球

> **AI 项目声明**：本项目是一个 AI 项目。项目代码、工作流和文档主要由 AI 根据需求生成、修改和维护；人类主要负责提出设计及使用需求，以及上传代码等必要的手工工作。AI 生成不等于已通过所有 Android 设备的实机验证，发布前仍应以 GitHub Actions 构建结果和实际安装体验为准。

本项目是 Android 本地离线语音识别悬浮球。用户在任意应用的文字输入框附近操作悬浮球，说话后识别文本会写入当前输入框；不替换、不修改用户正在使用的输入法。

- **离线识别**：识别过程在手机本机运行，不上传录音。
- **中英自动识别**：TinyLID 判断中文或英文，再选择对应 TinyASR 模型。
- **双击动作可配置**：默认切换中文/英文优先，也可设置为清空当前输入框全部内容。
- **流式输入**：临时识别文字实时更新，确认文字后固定写入输入框。
- **本地模型更新**：可从设备文件夹导入四个模型文件，不必为更新模型重新编译 APK。
- **平台**：Android 8.0+（API 26+），当前仅支持 ARM64（`arm64-v8a`）设备。

## 一、安装与首次设置

1. 从 GitHub Actions Artifact 或 GitHub Releases 下载 `TinyASR-Ball-x.y.z.apk` 并安装。
2. 首次打开应用，按页面提示授予以下权限：
   - 麦克风：录制待识别语音。
   - 显示在其他应用上层：显示悬浮球。
   - 无障碍服务：检测当前输入框并把识别文字写入输入框。
   - Android 13+ 通知权限：显示识别中的前台服务通知；拒绝通知权限不代表录音权限被授予。
3. Android 13+ 侧载应用如果提示“受限制的设置”，进入系统设置 → 应用 → TinyASR识别球 → 右上角菜单 → **允许受限制的设置**，再返回无障碍服务页开启服务。
4. 回到应用首页，确认麦克风、悬浮窗和无障碍服务状态均已授权。
5. 打开任意应用，点选可编辑的文字输入框，悬浮球应出现在屏幕上。

## 二、悬浮球操作

| 操作 | 功能 |
|---|---|
| 单击 | 开始识别；识别过程中再次单击则停止并提交最后一段文字。单击事件会等待系统双击识别时间，以区分单击和双击。 |
| 双击 | 执行设置页中选择的双击动作。默认在“中文优先”和“英文优先”之间切换；也可设置为清空当前焦点输入框的全部内容。 |
| 长按 | 直接打开悬浮球设置界面。 |
| 拖动 | 移动悬浮球；松手后自动保存坐标，下次显示时恢复。首次使用默认水平居中。 |

悬浮球不会获取输入焦点。识别文字通过无障碍服务写入当前输入框，因此不会切换或修改正在使用的输入法。切换到另一个输入框时，当前识别会停止，以避免把文字写入错误位置。

## 三、应用设置

### 1. 中英识别优先级

在设置页选择“中文优先”或“英文优先”。TinyLID 仍会先判断语音语言；当语言概率接近、语音太短或无法判断时，才使用优先语言。若双击动作设置为“切换优先识别中英文”，双击悬浮球也可以快速切换此选项。

### 2. 双击悬浮球动作

在“悬浮球”设置区域选择双击动作：

- **切换优先识别中英文（默认）**：在中文优先与英文优先之间切换，设置立即保存；正在进行的识别会话不热切换，新优先级从下一次识别开始生效。
- **清空当前输入框所有内容**：清空当前焦点所在的可编辑输入框全部文字，而不只是删除 TinyASR 本次输入的内容。若正在识别，会先停止识别再执行清空。具体输入框是否支持清空取决于目标应用对 Android 无障碍 `ACTION_SET_TEXT` 的支持。

### 3. 悬浮球启用与位置

设置页可以启用或禁用悬浮球。首次显示时水平居中；用户拖动后保存屏幕坐标，后续显示会恢复上次位置，并在屏幕尺寸变化时限制在可见范围内。

### 4. 静音自动停止

设置页提供以下选项：

- 关闭
- 5 秒
- 10 秒（默认）
- 15 秒
- 30 秒

识别过程中，Silero VAD 持续检测语音活动；达到设定静音时长后自动停止识别。它判断的是语音活动，不是简单地判断麦克风是否有电平或环境中是否存在任意声音。建议在嘈杂环境中适当延长时间或关闭自动停止。

### 5. 导入或更新本地模型

将同一兼容版本的以下四个模型文件放在同一个文件夹中：

```text
zh.tzf              或 zh.tzf.gz
en-ru-uk.tzf        或 en-ru-uk.tzf.gz
tinylid.bin         或 tinylid.bin.gz
silero_vad.onnx     或 silero_vad.onnx.gz
```

在应用设置页选择“选择本地模型文件夹”，授予文件读取权限后导入。应用会将文件复制到自身私有目录并优先使用导入版本，不会修改原文件。更新时重新选择包含新模型的目录即可。选择“恢复使用内置模型”可清除导入模型并切回 APK 内置版本。导入模型必须与当前 TinyASR 原生运行库兼容；建议先停止识别再更新模型。

## 四、权限与隐私说明

| 权限 | 用途 | 未授权影响 |
|---|---|---|
| `RECORD_AUDIO` | 本地录音 | 无法开始识别 |
| `SYSTEM_ALERT_WINDOW` | 显示悬浮球 | 无法在其他应用上显示悬浮球 |
| 无障碍服务 | 识别输入框位置并写入文本 | 无法自动定位输入框或注入文字 |
| `POST_NOTIFICATIONS`（Android 13+） | 显示前台服务通知 | 通知展示受限；不替代麦克风权限 |

识别过程使用本机麦克风和本地模型，不需要联网。联网仅用于 GitHub Actions 构建时获取上游源码/模型，或用户主动更新应用/模型。无障碍服务仅用于识别当前可编辑控件和写入识别结果。

## 五、GitHub 自动检查与自动发布

项目包含两个工作流：

- `.github/workflows/check-upstream.yml`：每天 **21:00 UTC** 自动检查上游。
- `.github/workflows/build-apk.yml`：编译 APK，并在自动上游更新时创建 GitHub Release。

上游分别检查：

- 模型仓库：[TelegramMessenger/TinyASR](https://huggingface.co/TelegramMessenger/TinyASR)
- Rust/C API 运行库：[dkaraush/tinyasr](https://github.com/dkaraush/tinyasr)

发现任一上游仓库有新提交时，检查工作流会更新 `.github/upstream-versions.json`，自动递增 Android `versionCode` 和 `versionName` 的补丁版本（例如 `1.0.3` → `1.0.4`），提交更新后通过 `workflow_call` 启动 `build-apk.yml`。构建成功后创建对应 `v1.0.4` 标签的 GitHub Release，并附上 `TinyASR-Ball-1.0.4.apk`。若上游没有更新，不会触发编译或发布。若构建失败，待处理的上游版本会保留，下一次定时检查会使用同一个应用版本重试，不会反复递增版本号。

### 启用与手动运行

1. 将本项目全部文件（包括隐藏的 `.github` 目录）上传到 GitHub 仓库默认分支。
2. 在仓库 Settings → Actions → General → Workflow permissions 中，允许 Actions 读写仓库内容（Read and write permissions），以便检查工作流提交版本号和上游锁定文件。
3. 确认 Actions 未被禁用。GitHub 定时任务使用 UTC 时间，`0 21 * * *` 即每天 UTC 21:00（北京时间次日 05:00）。GitHub 可能在高负载时延迟定时任务。
4. 可在 Actions → **Check TinyASR upstream** → Run workflow 手动执行上游检查。
5. 可在 Actions → **Build TinyASR Ball APK** → Run workflow 手动编译。手动构建默认不创建 Release；需要发布时勾选 `publish_release`，工作流会自动递增版本号并推送版本提交。`release_tag` 留空时自动使用 `v版本号`，也可以手动填写标签。
6. 如果通过 Git 标签触发发布（`v*`），请先在 `app/build.gradle.kts` 中同时递增 `versionName` 和 `versionCode`，再推送标签，确保 APK 版本号与标签一致。

自动上游更新构建会调用 `build-apk.yml` 的可复用工作流入口，不需要额外配置 Personal Access Token。若仓库启用了保护默认分支的规则，需允许 Actions bot 更新版本文件，或调整规则，否则自动版本提交会失败。

### 构建流程与产物

构建工作流执行以下步骤：

1. 设置 JDK 17、Android SDK API 35、Build Tools 35.0.0、NDK 26.3.11579264、CMake 3.22.1。
2. 安装 Rust 与 `aarch64-linux-android` 目标。
3. 按指定的 GitHub 上游提交编译 TinyASR ARM64 原生库和 JNI 桥接库。
4. 按指定 Hugging Face 模型提交下载四个模型文件。
5. 检查模型压缩完整性、APK 内模型条目和 `lib/arm64-v8a/libtinyasr_jni.so`。
6. 编译 Release APK，按 Gradle 的版本号命名。
7. 上传 Actions Artifact；自动上游更新时额外创建 GitHub Release。

APK 命名格式：`TinyASR-Ball-版本号.apk`。每次自动发布都会递增 `versionCode` 和补丁版本号，保证新版本可被 Android 识别为升级版本。

### 正式签名（强烈建议）

为保证以后可以直接覆盖安装升级，所有发布版本必须使用同一份正式签名密钥。未配置时工作流使用 Debug 密钥；Debug 密钥不应作为长期正式发布方案，且不同仓库/构建环境可能无法保持一致。

在仓库 Settings → Secrets and variables → Actions 中配置：

| Secret | 内容 |
|---|---|
| `KEYSTORE_BASE64` | `base64 -w0 release.jks` 的输出 |
| `KEYSTORE_PASSWORD` | 密钥库密码 |
| `KEY_ALIAS` | 密钥别名 |
| `KEY_PASSWORD` | 密钥密码 |

生成密钥示例：

```bash
keytool -genkeypair -v -keystore release.jks -alias tinyasr -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 release.jks
```

妥善备份密钥库及密码。丢失密钥后，使用该密钥签名的应用将无法通过普通 APK 安装方式升级。

## 六、本地编译（可选）

需要 Linux 或 macOS、JDK 17、Android SDK（API 35、Build Tools 35.0.0）、NDK 26.3.11579264、CMake 3.22.1，以及 Rust（含 `aarch64-linux-android` 目标）。

```bash
export ANDROID_NDK="$ANDROID_SDK_ROOT/ndk/26.3.11579264"
export TINYASR_REF="ded454f"  # GitHub 运行库提交
export HF_MODEL_REF="0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239"  # Hugging Face 模型提交
bash scripts/build_native.sh
gradle :app:assembleRelease
```

模型下载会在 Gradle 构建时自动执行。也可以单独运行 `bash scripts/fetch_models.sh`。本地编译产物位于 `app/build/outputs/apk/release/`。

## 七、项目结构

- `app/src/main/java/com/tinyasr/ball/BallOverlay.kt`：悬浮球、单击/双击/长按、拖动和位置保存。
- `TinyAsrAccessibilityService.kt`：焦点监听、悬浮球定位、事件分发和文本写入协调。
- `AsrEngine.kt`：录音、TinyLID 语种判断、流式识别和静音自动停止。
- `LanguageChooser.kt`：中英语种优先级裁决。
- `TextInjector.kt`：通过无障碍接口将识别文本写入输入框。
- `ModelHub.kt`：内置模型解压、本地模型导入与模型加载。
- `Prefs.kt`：用户选项及悬浮球坐标持久化。
- `app/src/main/cpp/tinyasr_jni.cpp`：JNI 桥接。
- `scripts/build_native.sh`：交叉编译 ARM64 原生运行库。
- `scripts/fetch_models.sh`：下载并校验 Hugging Face 模型。
- `.github/workflows/check-upstream.yml`：上游定时检查、自动递增版本。
- `.github/workflows/build-apk.yml`：APK 编译、校验、Artifact 上传与 Release 发布。

## 八、常见问题

- **悬浮球不显示**：检查悬浮窗权限、无障碍服务和“启用悬浮球”开关；部分全屏游戏或特殊窗口可能不支持。
- **无法写入文字**：部分自绘输入框、游戏输入框或特殊 WebView 不支持无障碍 `ACTION_SET_TEXT`。
- **识别中修改输入框后停止**：这是保护机制，避免覆盖用户手动输入。
- **提示缺少模型**：确认使用的是完整构建产物，并检查 Actions 中模型下载和 APK 内容校验步骤。
- **首次启动较慢**：首次使用会把 APK 内压缩模型解压到应用私有目录；后续启动无需重复解压。
- **自动停止过早**：增大静音时长或关闭自动停止；嘈杂环境可能影响 VAD 判断。
- **双击被当成单击**：双击需在系统双击时间内完成；单击响应会有短暂延迟，这是为了区分双击手势。清空动作无效时，检查目标应用是否支持无障碍文本设置。
- **升级时提示签名冲突**：新旧 APK 使用的签名密钥不同。请用相同正式密钥构建所有后续版本；如旧版使用临时 Debug 密钥，需先卸载旧版（应用私有设置和导入模型也会被清除）。

## 九、已知限制与后续优化建议

- 双击切换优先语言只影响下一次识别；当前正在进行的识别不会热切换模型。清空动作依赖目标输入框支持无障碍 `ACTION_SET_TEXT`。
- 当前上游检查以两个仓库的最新提交为依据；README、许可证等非模型/非运行库文件的提交也可能触发一次构建。后续可进一步改为逐个比较模型文件哈希和运行库源码目录变更，减少无效构建。
- 当前支持中文和英文优先识别；TinyASR 模型可能包含更多语言，但应用侧尚未提供完整语言选择界面。
- 临时识别文本是普通文本替换，不是输入法组合态文字；某些输入框可能出现光标/选择状态限制。
- 目前只构建 ARM64 APK，不支持 x86/x86_64 Android 模拟器及 32 位 ARM 设备。
- 建议后续增加：悬浮球透明度/大小/贴边吸附；可选识别语言和中英混合策略；录音音量/VAD 状态提示；模型文件 SHA-256 校验与导入前兼容性清单；构建失败自动保留上游锁定版本并提供重试；发布前真机回归测试清单。

## 十、许可

请分别遵守本项目代码、TinyASR 运行库、模型及 Silero VAD 的上游许可证和版权声明。上游仓库的许可证可能随时间变化；分发前应以对应提交中的 LICENSE 文件及模型仓库许可证为准，并保留必要声明。
