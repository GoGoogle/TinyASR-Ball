package com.tinyasr.ball

import android.os.Handler
import android.os.Looper

/**
 * 识别引擎（后台线程）与无障碍服务（主线程）之间的事件通道。
 * 所有事件都会切回主线程再分发。
 */
object AsrBus {

    fun interface Listener {
        fun onEvent(event: AsrEvent)
    }

    @Volatile
    var listener: Listener? = null

    private val main = Handler(Looper.getMainLooper())

    fun post(event: AsrEvent) {
        main.post { listener?.onEvent(event) }
    }
}
