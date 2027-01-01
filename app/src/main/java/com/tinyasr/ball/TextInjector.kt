package com.tinyasr.ball

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.max
import kotlin.math.min

/**
 * 通过无障碍接口把识别文字写入当前输入框（ACTION_SET_TEXT）。
 *
 * 写入内容 = prefix（光标前原有文字）+ 空格（需要时）+ committed（已确定）+ partial（临时）+ suffix（光标后原有文字）。
 * 每次都整体写回，并把光标放在临时文字的末尾。
 * 不切换输入法、不抢焦点，因此其它输入法照常可用。
 */
class TextInjector {

    private var node: AccessibilityNodeInfo? = null
    private var prefix = ""
    private var suffix = ""
    private var committed = ""
    private var partial = ""
    private var lastWritten: String? = null

    /** 出现异常（输入框被修改、应用不支持写入等）时回调，本次识别会被停止。 */
    var onAbort: ((String) -> Unit)? = null

    val target: AccessibilityNodeInfo?
        get() = node

    /** 开始一次识别：记录输入框原有内容与光标位置。 */
    fun begin(field: AccessibilityNodeInfo): Boolean {
        if (!field.refresh()) return false
        val full = if (field.isShowingHintText) "" else field.text?.toString().orEmpty()
        val s = field.textSelectionStart.let { if (it < 0) full.length else it }
        val e = field.textSelectionEnd.let { if (it < 0) s else it }
        val a = min(s, e).coerceIn(0, full.length)
        val b = max(s, e).coerceIn(0, full.length)
        prefix = full.substring(0, a)
        suffix = full.substring(b)
        committed = ""
        partial = ""
        lastWritten = null
        node = field
        return true
    }

    /** 临时文字：替换当前尚未确定的部分。 */
    fun onPartial(text: String) {
        if (node == null) return
        partial = text
        render()
    }

    /** 稳定文字：追加到已确定的部分之后，并清除临时文字。 */
    fun onCommit(text: String) {
        if (node == null) return
        committed += text
        partial = ""
        render()
    }

    fun end() {
        node = null
        committed = ""
        partial = ""
        lastWritten = null
    }

    private fun abort(reason: String) {
        val cb = onAbort
        end()
        cb?.invoke(reason)
    }

    private fun render() {
        val n = node ?: return
        if (!n.refresh()) {
            abort("输入框已失效，已停止识别")
            return
        }
        // 识别期间如果用户手动改了输入框内容，立即停止，避免覆盖用户的输入
        val current = n.text?.toString().orEmpty()
        val expected = lastWritten
        if (expected != null && current != expected) {
            abort("检测到输入框被修改，已停止识别")
            return
        }

        val body = committed + partial
        // 光标前是英文字母/数字、要写入的是英文单词时，自动补一个空格
        val lead = if (prefix.isNotEmpty() && body.isNotEmpty() &&
            isAsciiWordChar(prefix.last()) && isAsciiWordChar(body.first())
        ) " " else ""
        val insert = lead + body
        val full = prefix + insert + suffix

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, full)
        }
        if (!n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            abort("当前应用不支持写入文字")
            return
        }
        lastWritten = full

        val cursor = prefix.length + insert.length
        val sel = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, cursor)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cursor)
        }
        n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel)
    }

    private fun isAsciiWordChar(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'

    companion object {
        /** 清空指定的可编辑输入框全部内容。 */
        fun clear(field: AccessibilityNodeInfo): Boolean {
            if (!field.isEditable || !field.refresh()) return false
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
            }
            return field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }

        /** 找到当前拥有焦点的可编辑输入框（优先活动窗口，其次遍历所有窗口）。 */
        fun findFocusedEditable(service: AccessibilityService): AccessibilityNodeInfo? {
            val focus = service.rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (focus != null && focus.isEditable) return focus

            val windows = service.windows ?: return null
            for (w in windows) {
                val node = w.root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (node != null && node.isEditable) return node
            }
            return null
        }
    }
}
