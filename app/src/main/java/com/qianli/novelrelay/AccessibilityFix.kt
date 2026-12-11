package com.qianli.novelrelay

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * 无障碍服务的"自恢复"。
 *
 * 安卓不允许普通应用开启无障碍服务。但如果应用持有 WRITE_SECURE_SETTINGS
 * （只能靠 adb 一次性授予），就可以直接把本服务写回已开启列表。
 *
 * 授权命令：
 *   adb shell pm grant com.qianli.novelrelay android.permission.WRITE_SECURE_SETTINGS
 */
object AccessibilityFix {

    fun canWrite(ctx: Context): Boolean = try {
        ctx.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    private fun selfName(ctx: Context): String =
        ComponentName(ctx, AccessService::class.java).flattenToString()

    /** 已在开启列表里？ */
    fun isInList(ctx: Context): Boolean {
        val cur = try {
            Settings.Secure.getString(
                ctx.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            )
        } catch (_: Throwable) {
            null
        } ?: return false
        return cur.split(':').any { it.equals(selfName(ctx), true) }
    }

    /** 尝试把自己写回已开启列表；成功与否都返回布尔 */
    fun enable(ctx: Context): Boolean {
        if (!canWrite(ctx)) {
            Logs.i("自恢复失败：没有 WRITE_SECURE_SETTINGS 权限")
            return false
        }
        if (isInList(ctx)) return true
        val cur = try {
            Settings.Secure.getString(
                ctx.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            )
        } catch (_: Throwable) {
            null
        }.orEmpty()
        val next = if (cur.isBlank()) selfName(ctx) else "$cur:${selfName(ctx)}"
        return try {
            Settings.Secure.putString(
                ctx.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                next
            )
            Settings.Secure.putInt(
                ctx.contentResolver,
                Settings.Secure.ACCESSIBILITY_ENABLED,
                1
            )
            Logs.i("已把无障碍服务写回开启状态")
            true
        } catch (t: Throwable) {
            Logs.i("写无障碍设置失败：${t.message}")
            false
        }
    }

    /** 授权命令，供界面展示 */
    fun grantCommand(): String =
        "adb shell pm grant com.qianli.novelrelay android.permission.WRITE_SECURE_SETTINGS"
}
