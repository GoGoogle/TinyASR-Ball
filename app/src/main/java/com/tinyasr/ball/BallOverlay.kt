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
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import kotlin.math.hypot

/**
 * 悬浮球。
 *  - TYPE_APPLICATION_OVERLAY（需要“显示在其他应用上层”权限）
 *  - FLAG_NOT_FOCUSABLE：不抢输入框焦点，键盘与光标保持不变，不影响其它输入法
 *  - 单击开始/停止识别；双击执行设置的操作；长按打开设置；拖动移动位置
 */
class BallOverlay(
    private val context: Context,
    private val onTap: () -> Unit,
    private val onDoubleTap: () -> Unit,
    private val onLongPress: () -> Unit,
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
        contentDescription = "TinyASR语音输入，单击开始或停止，双击执行设置的操作，长按打开设置，拖动移动"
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
        x = if (Prefs.hasBallPosition(context)) Prefs.ballX(context)
            else (screenW - sizePx) / 2
        y = if (Prefs.hasBallPosition(context)) Prefs.ballY(context) else screenH / 3
    }

    private var attached = false
    private val handler = Handler(Looper.getMainLooper())
    private var longPressed = false
    private var pendingTap = false
    private var secondTapCandidate = false
    private var lastTapAt = 0L
    private var lastTapX = 0f
    private var lastTapY = 0f
    private val doubleTapTimeout = ViewConfiguration.getDoubleTapTimeout().toLong()
    private val singleTapRunnable = Runnable {
        if (pendingTap) {
            pendingTap = false
            onTap()
        }
    }
    private val longPressRunnable = Runnable {
        if (!dragging) {
            longPressed = true
            handler.removeCallbacks(singleTapRunnable)
            pendingTap = false
            secondTapCandidate = false
            onLongPress()
        }
    }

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
                    longPressed = false
                    val now = android.os.SystemClock.uptimeMillis()
                    secondTapCandidate = pendingTap && now - lastTapAt <= doubleTapTimeout &&
                        hypot((e.rawX - lastTapX).toDouble(), (e.rawY - lastTapY).toDouble()) <= slop * 2
                    if (secondTapCandidate) {
                        handler.removeCallbacks(singleTapRunnable)
                        pendingTap = false
                    } else if (pendingTap) {
                        handler.removeCallbacks(singleTapRunnable)
                        pendingTap = false
                        onTap()
                    }
                    handler.postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && hypot(dx.toDouble(), dy.toDouble()) > slop) {
                        dragging = true
                        handler.removeCallbacks(longPressRunnable)
                    }
                    if (dragging) {
                        params.x = startX + dx.toInt()
                        params.y = startY + dy.toInt()
                        clampAndUpdate()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPressRunnable)
                    if (dragging) {
                        handler.removeCallbacks(singleTapRunnable)
                        pendingTap = false
                        secondTapCandidate = false
                        Prefs.setBallPosition(context, params.x, params.y)
                    } else if (longPressed) {
                        handler.removeCallbacks(singleTapRunnable)
                        pendingTap = false
                        secondTapCandidate = false
                    } else if (secondTapCandidate) {
                        secondTapCandidate = false
                        handler.removeCallbacks(singleTapRunnable)
                        pendingTap = false
                        onDoubleTap()
                    } else {
                        pendingTap = true
                        lastTapAt = android.os.SystemClock.uptimeMillis()
                        lastTapX = e.rawX
                        lastTapY = e.rawY
                        handler.removeCallbacks(singleTapRunnable)
                        handler.postDelayed(singleTapRunnable, doubleTapTimeout)
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    secondTapCandidate = false
                    true
                }
                else -> false
            }
        }
    }

    fun show() {
        if (attached) return
        clampAndUpdate()
        runCatching { wm.addView(root, params) }.onSuccess { attached = true }
    }

    fun hide() {
        handler.removeCallbacks(longPressRunnable)
        handler.removeCallbacks(singleTapRunnable)
        pendingTap = false
        if (!attached) return
        runCatching { wm.removeViewImmediate(root) }
        attached = false
    }

    /** 显示悬浮球；位置由用户上次拖动位置或默认屏幕水平居中位置决定。 */
    fun anchorTo(bounds: Rect) {
        show()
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
