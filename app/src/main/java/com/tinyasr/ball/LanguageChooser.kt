package com.tinyasr.ball

/**
 * 中英语种选择（只看 TinyLID 给出的概率）。
 *
 * - 无法判断（其它语言占优、语音太短、没有语音）时使用优先语言。
 * - 两种语言都可能时，优先语言只有在对方概率明显更高（超过 PRIORITY_MARGIN 倍）时才会被替换。
 *   因此“中文优先”时，英文只有在明显更像英文时才会被选中，反之亦然。
 */
object LanguageChooser {

    /** 优先语言的容忍倍数：对方概率需要超过优先语言的这么多倍才会被选中。 */
    const val PRIORITY_MARGIN = 1.5f

    fun choose(pZh: Float, pEn: Float, pOther: Float, priority: Lang): Lang {
        if (maxOf(pZh, pEn) <= pOther) return priority
        return when (priority) {
            Lang.ZH -> if (pEn > pZh * PRIORITY_MARGIN) Lang.EN else Lang.ZH
            Lang.EN -> if (pZh > pEn * PRIORITY_MARGIN) Lang.ZH else Lang.EN
        }
    }
}
