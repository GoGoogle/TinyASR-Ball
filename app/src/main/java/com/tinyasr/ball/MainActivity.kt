package com.tinyasr.ball

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

/**
 * 设置与权限引导页。
 * 启动时会依次自动请求：麦克风 -> 通知 -> 显示在其他应用上层 -> 无障碍服务（每项每次启动只自动请求一次）。
 * 悬浮球点击时如果缺少麦克风权限，也会从这里拉起并请求。
 */
class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_REQUEST = "request"
        const val REQ_MIC = "mic"

        fun requestPermission(context: Context, what: String) {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(EXTRA_REQUEST, what),
            )
        }

        private const val KEY_ASKED = "asked"
    }

    private val autoAsked = mutableSetOf<String>()

    private val micLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshUi()
    }
    private val notifLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshUi()
    }
    private val modelFolderLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val result = ModelFiles.importFolder(this, uri)
                ModelHub.reload()
                Toast.makeText(this, result, Toast.LENGTH_LONG).show()
                refreshUi()
            } catch (e: Exception) {
                Toast.makeText(this, "模型导入失败：${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private lateinit var content: LinearLayout
    private lateinit var micStatus: TextView
    private lateinit var overlayStatus: TextView
    private lateinit var a11yStatus: TextView
    private lateinit var modelStatus: TextView
    private lateinit var ballSwitch: Switch

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.getStringArrayList(KEY_ASKED)?.let { autoAsked.addAll(it) }
        buildUi()
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(KEY_ASKED, ArrayList(autoAsked))
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
        autoRequestNext()
    }

    /** 由悬浮球拉起时，直接请求对应权限。 */
    private fun handleIntent(i: Intent?) {
        if (i?.getStringExtra(EXTRA_REQUEST) == REQ_MIC && !Permissions.hasMic(this)) {
            autoAsked.add(REQ_MIC)
            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    /** 未授权时自动打开应用并依次请求权限；已请求过的项目不会反复弹出。 */
    private fun autoRequestNext() {
        when {
            !Permissions.hasMic(this) && autoAsked.add("mic") ->
                micLauncher.launch(Manifest.permission.RECORD_AUDIO)
            needNotificationPermission() && autoAsked.add("notif") ->
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            !Permissions.hasOverlay(this) && autoAsked.add("overlay") ->
                openOverlaySettings()
            !Permissions.hasAccessibility(this) && autoAsked.add("a11y") ->
                openAccessibilitySettings()
        }
    }

    private fun needNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

    private fun refreshUi() {
        setStatus(micStatus, Permissions.hasMic(this), "麦克风：录制语音")
        setStatus(overlayStatus, Permissions.hasOverlay(this), "显示在其他应用上层：显示悬浮球")
        setStatus(a11yStatus, Permissions.hasAccessibility(this), "无障碍服务：定位输入框并写入文字")
        modelStatus.text = checkModels()
        TinyAsrAccessibilityService.instance?.refreshBall()
    }

    private fun setStatus(view: TextView, ok: Boolean, label: String) {
        view.text = (if (ok) "✅ 已授权  " else "❌ 未授权  ") + label
        view.setTextColor(if (ok) Color.parseColor("#2E7D32") else Color.parseColor("#C62828"))
    }

    private fun checkModels(): String {
        val problems = mutableListOf<String>()
        if (runCatching { System.loadLibrary("tinyasr_jni") }.isFailure) {
            problems += "原生库 libtinyasr_jni.so 未内置（APK 不包含 arm64 原生库）"
        }
        if (ModelFiles.missingAssets(this).isNotEmpty() && !ModelFiles.hasImported(this)) {
            problems += ModelFiles.describeMissing(this)
        }
        if (problems.isNotEmpty()) return "模型状态异常：\n${problems.joinToString("\n")}"
        val source = if (ModelFiles.hasImported(this)) "已选择本地模型" else "使用 APK 内置模型"
        return "模型状态正常（$source）。\n支持中文、英文识别及 TinyLID 语种判断。\n可通过下方按钮导入模型文件夹；导入后优先使用本地模型，清除后恢复内置模型。"
    }

    // ---------------- 界面 ----------------

    private fun buildUi() {
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(28))
        }
        setContentView(ScrollView(this).apply { addView(content) })

        content.addView(text("TinyASR识别球", 24f, bold = true))
        content.addView(
            text(
                "本地离线语音识别。在任意应用点击文字输入框，输入框旁会出现悬浮球；" +
                    "点击悬浮球开始说话（变红），再点一次结束。识别文字实时显示在输入框中，" +
                    "一句话说完后自动固定下来。所有识别都在手机本机完成，不需要联网。",
                14f,
            ),
        )

        content.addView(section("一、必要权限"))
        micStatus = addPermissionRow { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
        overlayStatus = addPermissionRow { openOverlaySettings() }
        a11yStatus = addPermissionRow { openAccessibilitySettings() }
        content.addView(
            text(
                "提示：如果无障碍开关提示“受限制的设置”（侧载 APK 的常见情况），请点下方按钮打开应用信息，" +
                    "右上角菜单选择“允许受限制的设置”，然后回到无障碍服务中开启。",
                13f,
            ),
        )
        content.addView(button("打开应用信息（允许受限制的设置）") { openAppDetails() })

        content.addView(section("二、中英识别优先级"))
        content.addView(
            text(
                "TinyLID 会先判断这句话是中文还是英文，再启动对应的 TinyASR 识别模型。" +
                    "两种语言的概率接近时，优先选择这里设定的语言；语音太短或是其它语言时也使用优先语言。",
                13f,
            ),
        )
        content.addView(buildLanguageGroup())

        content.addView(section("三、悬浮球"))
        ballSwitch = Switch(this@MainActivity).apply {
            text = "启用悬浮球"
            textSize = 15f
            isChecked = Prefs.ballEnabled(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                Prefs.setBallEnabled(this@MainActivity, checked)
                TinyAsrAccessibilityService.instance?.refreshBall()
            }
        }
        content.addView(ballSwitch)
        content.addView(
            text(
                "悬浮球首次显示时位于屏幕水平中间；拖动后会记住位置，下次显示时恢复。" +
                    "单击开始/停止识别，双击执行下方设置的操作，长按进入本设置界面。拖动后会保存位置。悬浮球不会抢走输入框焦点，也不会切换或修改你正在使用的输入法。",
                13f,
            ),
        )

        content.addView(text("双击悬浮球执行", 14f, bold = true))
        content.addView(buildDoubleTapActionGroup())

        content.addView(section("四、静音自动停止"))
        content.addView(text("识别过程中，连续检测不到语音达到设定时长后自动停止。设置为关闭则不自动停止。", 13f))
        content.addView(buildSilenceTimeoutGroup())

        content.addView(section("五、模型"))
        modelStatus = text("", 13f)
        content.addView(modelStatus)
        content.addView(button("选择本地模型文件夹") { modelFolderLauncher.launch(null) })
        content.addView(button("恢复使用内置模型") {
            ModelFiles.clearImported(this)
            Toast.makeText(this, "已切换为内置模型，下一次识别时生效。", Toast.LENGTH_LONG).show()
            refreshUi()
        })
        content.addView(text(
            "请先将同一版本的四个模型文件放在一个文件夹中：zh.tzf、en-ru-uk.tzf、tinylid.bin、silero_vad.onnx。也支持对应的 .gz 压缩文件。选择该文件夹即可导入；应用会复制到私有目录，不会修改原文件。建议停止语音识别后再更新模型。",
            13f,
        ))
    }

    private fun buildLanguageGroup(): RadioGroup {
        val zh = RadioButton(this).apply {
            text = "中文优先（默认）"
            id = View.generateViewId()
        }
        val en = RadioButton(this).apply {
            text = "英文优先"
            id = View.generateViewId()
        }
        val group = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
            addView(zh)
            addView(en)
        }
        group.check(if (Prefs.langPriority(this) == "en") en.id else zh.id)
        group.setOnCheckedChangeListener { _, id ->
            Prefs.setLangPriority(this, if (id == en.id) "en" else "zh")
        }
        return group
    }

    private fun buildDoubleTapActionGroup(): RadioGroup {
        val language = RadioButton(this).apply {
            text = "切换优先识别中英文（默认）"
            id = View.generateViewId()
        }
        val clear = RadioButton(this).apply {
            text = "清空当前输入框所有内容"
            id = View.generateViewId()
        }
        val group = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
            addView(language)
            addView(clear)
        }
        group.check(if (Prefs.doubleTapAction(this) == "clear") clear.id else language.id)
        group.setOnCheckedChangeListener { _, id ->
            Prefs.setDoubleTapAction(this, if (id == clear.id) "clear" else "language")
        }
        return group
    }

    private fun buildSilenceTimeoutGroup(): RadioGroup {
        val options = listOf(0 to "关闭", 5 to "5秒", 10 to "10秒", 15 to "15秒", 30 to "30秒")
        val buttons = options.map { (seconds, label) ->
            RadioButton(this).apply {
                text = label
                tag = seconds
                id = View.generateViewId()
            }
        }
        val group = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            buttons.forEach { addView(it) }
        }
        val selected = buttons.firstOrNull { (it.tag as Int) == Prefs.silenceTimeout(this) } ?: buttons[0]
        group.check(selected.id)
        group.setOnCheckedChangeListener { _, checkedId ->
            val seconds = buttons.firstOrNull { it.id == checkedId }?.tag as? Int ?: 0
            Prefs.setSilenceTimeout(this, seconds)
        }
        return group
    }

    /** 添加一行权限：左侧状态文字，右侧“去授权”按钮。返回状态文字控件。 */
    private fun addPermissionRow(onClick: () -> Unit): TextView {
        val status = TextView(this).apply { textSize = 15f }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(status, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(button("去授权", onClick))
        }
        content.addView(row)
        return status
    }

    private fun section(title: String): TextView =
        text(title, 17f, bold = true).apply { setPadding(0, dp(20), 0, dp(6)) }

    private fun text(s: String, size: Float, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = s
            textSize = size
            setPadding(0, dp(4), 0, dp(4))
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

    private fun button(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            setOnClickListener { onClick() }
        }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun openOverlaySettings() {
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
    }

    private fun openAccessibilitySettings() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun openAppDetails() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }
}
