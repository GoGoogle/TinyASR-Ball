package com.tinyasr.ball

import android.content.Context

/** 本地设置（SharedPreferences）。 */
object Prefs {
    private const val FILE = "tinyasr_prefs"
    private const val KEY_PRIORITY = "lang_priority"   // "zh"（默认）或 "en"
    private const val KEY_BALL_ENABLED = "ball_enabled"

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
}
