package com.tinyasr.ball

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import kotlin.math.hypot

/**
 * 悬浮球。
 *  - TYPE_APPLICATION_OVERLAY（需要“显示在其他应用上层”权限）
 *  - FLAG_NOT_FOCUSABLE：不抢输入框焦点，键盘与光标保持不变，不影响其它输入法
 *  - 单击开始/停止识别；拖动可以移动位置
 */
class BallOverlay(
    private val context: Context,
    private val onTap: () -> Unit,
) {
    enum class State { IDLE, LOADING, LISTENING, ERROR }

    companion object {
        private val COLOR_IDLE = Color.parseColor("#1E88E5")
        private val COLOR_LOADING = Color.parseColor("#FB8C00")
        private val COLOR_LISTENING = Color.parseColor("#E53935")
        private val COLOR_ERROR = Color.parseColor("#6D4C41")
    }

    private val wm = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    private val screenW: Int
        get() = context.resources.displayMetrics.widthPixels
    private val screenH: Int
        get() = context.resources.displayMetrics.heightPixels
    private val sizePx = (56 * density).toInt()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    private val bg = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(COLOR_IDLE)
    }

    private val icon = ImageView(context).apply {
        setImageResource(R.drawable.ic_mic)
        setColorFilter(Color.WHITE)
    }

    private val label = TextView(context).apply {
        setTextColor(Color.WHITE)
        textSize = 15f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        visibility = View.GONE
    }

    private val root = FrameLayout(context).apply {
        background = bg
        alpha = 0.92f
        elevation = 6 * density
        contentDescription = "TinyASR语音输入"
        addView(
            icon,
            FrameLayout.LayoutParams((24 * density).toInt(), (24 * density).toInt(), Gravity.CENTER),
        )
        addView(
            label,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    private val params = WindowManager.LayoutParams(
        sizePx,
        sizePx,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = screenW - sizePx - (12 * density).toInt()
        y = screenH / 3
    }

    private var attached = false
    private var anchor: Rect? = null

    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var dragging = false

    init {
        root.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startX = params.x
                    startY = params.y
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && hypot(dx.toDouble(), dy.toDouble()) > slop) dragging = true
                    if (dragging) {
                        params.x = startX + dx.toInt()
                        params.y = startY + dy.toInt()
                        clampAndUpdate()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) onTap()
                    true
                }
                MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
    }

    fun show() {
        if (attached) return
        runCatching { wm.addView(root, params) }.onSuccess { attached = true }
    }

    fun hide() {
        if (!attached) return
        runCatching { wm.removeViewImmediate(root) }
        attached = false
        anchor = null
    }

    /**
     * 贴近当前输入框右侧。输入框没有变化时不移动，
     * 所以用户拖动后的位置会保留，直到切换到另一个输入框。
     */
    fun anchorTo(bounds: Rect) {
        show()
        if (anchor == bounds) return
        anchor = Rect(bounds)
        params.x = bounds.right - sizePx - (6 * density).toInt()
        params.y = bounds.centerY() - sizePx / 2
        clampAndUpdate()
    }

    fun setState(state: State) {
        bg.setColor(
            when (state) {
                State.IDLE -> COLOR_IDLE
                State.LOADING -> COLOR_LOADING
                State.LISTENING -> COLOR_LISTENING
                State.ERROR -> COLOR_ERROR
            },
        )
        val listening = state == State.LISTENING
        label.text = "…"
        label.visibility = if (listening) View.VISIBLE else View.GONE
        icon.visibility = if (listening) View.GONE else View.VISIBLE
    }

    /** 显示当前识别语言（中 / EN）。 */
    fun setLanguage(lang: Lang) {
        label.text = lang.label
    }

    private fun clampAndUpdate() {
        params.x = params.x.coerceIn(0, (screenW - sizePx).coerceAtLeast(0))
        params.y = params.y.coerceIn(0, (screenH - sizePx).coerceAtLeast(0))
        if (attached) runCatching { wm.updateViewLayout(root, params) }
    }
}
