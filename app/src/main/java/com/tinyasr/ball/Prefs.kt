package com.tinyasr.ball

import android.content.Context

/** 本地设置（SharedPreferences）。 */
object Prefs {
    private const val FILE = "tinyasr_prefs"
    private const val KEY_PRIORITY = "lang_priority"   // "zh"（默认）或 "en"
    private const val KEY_BALL_ENABLED = "ball_enabled"
    private const val KEY_BALL_X = "ball_x"
    private const val KEY_BALL_Y = "ball_y"
    private const val KEY_BALL_POSITION_SET = "ball_position_set"
    private const val KEY_SILENCE_TIMEOUT = "silence_timeout_seconds"
    private const val KEY_DOUBLE_TAP_ACTION = "double_tap_action"

    private fun sp(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** 语种优先级：语种无法判断时优先使用的语言。默认中文。 */
    fun langPriority(context: Context): String = sp(context).getString(KEY_PRIORITY, "zh") ?: "zh"

    fun setLangPriority(context: Context, code: String) {
        sp(context).edit().putString(KEY_PRIORITY, code).apply()
    }

    fun ballEnabled(context: Context): Boolean = sp(context).getBoolean(KEY_BALL_ENABLED, true)

    fun setBallEnabled(context: Context, enabled: Boolean) {
        sp(context).edit().putBoolean(KEY_BALL_ENABLED, enabled).apply()
    }

    fun hasBallPosition(context: Context): Boolean =
        sp(context).getBoolean(KEY_BALL_POSITION_SET, false)

    fun ballX(context: Context): Int = sp(context).getInt(KEY_BALL_X, 0)
    fun ballY(context: Context): Int = sp(context).getInt(KEY_BALL_Y, 0)

    fun setBallPosition(context: Context, x: Int, y: Int) {
        sp(context).edit()
            .putInt(KEY_BALL_X, x)
            .putInt(KEY_BALL_Y, y)
            .putBoolean(KEY_BALL_POSITION_SET, true)
            .apply()
    }

    /** 双击悬浮球动作：language（默认）或 clear。 */
    fun doubleTapAction(context: Context): String =
        sp(context).getString(KEY_DOUBLE_TAP_ACTION, "language") ?: "language"

    fun setDoubleTapAction(context: Context, action: String) {
        sp(context).edit()
            .putString(KEY_DOUBLE_TAP_ACTION, if (action == "clear") "clear" else "language")
            .apply()
    }

    /** 0 表示关闭自动停止。 */
    fun silenceTimeout(context: Context): Int =
        sp(context).getInt(KEY_SILENCE_TIMEOUT, 10)

    fun setSilenceTimeout(context: Context, seconds: Int) {
        sp(context).edit().putInt(KEY_SILENCE_TIMEOUT, seconds.coerceIn(0, 60)).apply()
    }
}
