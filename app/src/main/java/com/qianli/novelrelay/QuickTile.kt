package com.qianli.novelrelay

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * 通知栏快捷开关。
 * 点一下 = 恢复无障碍服务（如果有权限）+ 启动悬浮球，等同于"打开一次 App"。
 * 价值在于：App 被划掉、无障碍被系统关掉之后，不必去找 App 图标。
 */
class QuickTile : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        // 1. 无障碍被关掉就写回去（需要 WRITE_SECURE_SETTINGS，否则会静默失败）
        if (!Perms.isAccessibilityOn(this)) {
            AccessibilityFix.enable(this)
        }
        // 2. 把悬浮球摆出来
        if (!BallManager.alive && Perms.canOverlay(this)) {
            try {
                startForegroundService(Intent(this, OverlayService::class.java))
                Logs.i("快捷开关：已启动悬浮球")
            } catch (t: Throwable) {
                Logs.i("快捷开关启动悬浮球失败：${t.message}")
            }
        }
        syncTile()
        // 3. 如果无障碍没恢复成功，给个入口让用户去设置
        if (!Perms.isAccessibilityOn(this) || !Perms.canOverlay(this)) {
            openApp()
        }
    }

    private fun openApp() {
        val i = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                0,
                i,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            startActivityAndCollapse(pi)
        } else {
            startActivityAndCollapse(i)
        }
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        tile.label = "一键听书"
        tile.state = if (BallManager.alive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}
