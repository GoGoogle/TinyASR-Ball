package com.tinyasr.ball

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.content.ContextCompat

/** 三项必要权限的检查。 */
object Permissions {

    fun hasMic(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    /** 显示在其他应用的上层。 */
    fun hasOverlay(context: Context): Boolean = Settings.canDrawOverlays(context)

    /** 无障碍服务已开启且是本应用的服务。 */
    fun hasAccessibility(context: Context): Boolean {
        val am = context.getSystemService(AccessibilityManager::class.java) ?: return false
        return am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any {
            val info = it.resolveInfo.serviceInfo
            info.packageName == context.packageName &&
                info.name == TinyAsrAccessibilityService::class.java.name
        }
    }
}
