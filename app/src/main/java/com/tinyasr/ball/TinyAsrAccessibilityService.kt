package com.tinyasr.ball

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/**
 * 无障碍服务，负责三件事：
 *  1. 监听焦点变化，在可输入框旁显示悬浮球；
 *  2. 点击悬浮球时启动识别（未授权麦克风时自动打开应用请求权限）；
 *  3. 接收识别事件，把临时/稳定文字写入当前输入框。
 */
class TinyAsrAccessibilityService : AccessibilityService(), AsrBus.Listener {

    private var ball: BallOverlay? = null
    private val injector = TextInjector()
    private var sessionActive = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        injector.onAbort = { reason ->
            stopSession()
            Toast.makeText(this, reason, Toast.LENGTH_SHORT).show()
        }
        ball = BallOverlay(
            this,
            onTap = { onBallTap() },
            onDoubleTap = { onBallDoubleTap() },
            onLongPress = {
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            },
        )
        AsrBus.listener = this
        refreshBall()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        refreshBall()
    }

    override fun onInterrupt() {
        stopSession()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        stopSession()
        ball?.hide()
        ball = null
        AsrBus.listener = null
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        ball?.hide()
        super.onDestroy()
    }

    /** 根据当前焦点刷新悬浮球的显示与位置。 */
    fun refreshBall() {
        val b = ball ?: return
        if (!Prefs.ballEnabled(this) || !Permissions.hasOverlay(this)) {
            if (!sessionActive) b.hide()
            return
        }
        val focused = TextInjector.findFocusedEditable(this)

        // 识别中焦点切换到了别的输入框：结束本次识别，避免写错地方
        val current = injector.target
        if (sessionActive && focused != null && current != null && focused != current) {
            stopSession()
        }

        if (focused != null) {
            val bounds = Rect()
            focused.getBoundsInScreen(bounds)
            b.anchorTo(bounds)
        } else if (!sessionActive) {
            b.hide()
        }
    }

    private fun onBallDoubleTap() {
        if (Prefs.doubleTapAction(this) == "clear") {
            if (sessionActive) {
                AsrService.stop(this)
                sessionActive = false
                injector.end()
                ball?.setState(BallOverlay.State.IDLE)
            }
            val field = TextInjector.findFocusedEditable(this)
            if (field == null) {
                Toast.makeText(this, "未找到当前输入框", Toast.LENGTH_SHORT).show()
            } else if (TextInjector.clear(field)) {
                Toast.makeText(this, "已清空当前输入框", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "当前输入框不支持清空操作", Toast.LENGTH_SHORT).show()
            }
            return
        }

        val next = if (Prefs.langPriority(this) == "zh") "en" else "zh"
        Prefs.setLangPriority(this, next)
        val label = if (next == "zh") "中文优先" else "英文优先"
        val suffix = if (sessionActive) "，下次识别生效" else ""
        Toast.makeText(this, "已切换为$label$suffix", Toast.LENGTH_SHORT).show()
    }

    private fun onBallTap() {
        if (sessionActive) {
            AsrService.stop(this)
            return
        }
        if (!Permissions.hasMic(this)) {
            Toast.makeText(this, "请先授予麦克风权限", Toast.LENGTH_SHORT).show()
            MainActivity.requestPermission(this, MainActivity.REQ_MIC)
            return
        }
        val field = TextInjector.findFocusedEditable(this)
        if (field == null) {
            Toast.makeText(this, "请先点击一个文字输入框", Toast.LENGTH_SHORT).show()
            return
        }
        if (!injector.begin(field)) {
            Toast.makeText(this, "无法读取当前输入框", Toast.LENGTH_SHORT).show()
            return
        }
        sessionActive = true
        ball?.setState(BallOverlay.State.LOADING)
        try {
            AsrService.start(this, Prefs.langPriority(this))
        } catch (e: Exception) {
            sessionActive = false
            injector.end()
            ball?.setState(BallOverlay.State.ERROR)
            Toast.makeText(this, "无法启动语音识别：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopSession() {
        if (sessionActive) AsrService.stop(this)
    }

    override fun onEvent(event: AsrEvent) {
        when (event) {
            AsrEvent.Loading -> ball?.setState(BallOverlay.State.LOADING)
            AsrEvent.Listening -> ball?.setState(BallOverlay.State.LISTENING)
            is AsrEvent.Partial -> {
                ball?.setLanguage(event.lang)
                injector.onPartial(event.text)
            }
            is AsrEvent.Commit -> {
                ball?.setLanguage(event.lang)
                injector.onCommit(event.text)
            }
            is AsrEvent.Error -> {
                Toast.makeText(this, event.message, Toast.LENGTH_LONG).show()
                ball?.setState(BallOverlay.State.ERROR)
            }
            AsrEvent.Finished -> {
                sessionActive = false
                injector.end()
                ball?.setState(BallOverlay.State.IDLE)
                refreshBall()
            }
        }
    }

    companion object {
        /** 服务实例（设置页面用来立即刷新悬浮球）。 */
        @Volatile
        var instance: TinyAsrAccessibilityService? = null
            private set
    }
}
