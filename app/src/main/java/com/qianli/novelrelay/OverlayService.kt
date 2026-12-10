package com.qianli.novelrelay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

class OverlayService : Service() {

    private lateinit var wm: WindowManager
    private lateinit var lp: WindowManager.LayoutParams
    private lateinit var container: LinearLayout
    private lateinit var panel: LinearLayout
    private lateinit var ball: TextView
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Logs.init(this)
        startForegroundCompat()
        buildOverlay()
        Logs.i("悬浮球已启动")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        scope.cancel()
        try {
            wm.removeView(container)
        } catch (_: Throwable) {
        }
        Logs.i("悬浮球已停止")
        super.onDestroy()
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "悬浮球", NotificationManager.IMPORTANCE_LOW)
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("番茄接力运行中")
            .setContentText("点悬浮球 → 导入并开听")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
    }

    private fun buildOverlay() {
        wm = getSystemService(WindowManager::class.java)
        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        panel.addView(panelButton("导入并开听") { startScript(true) })
        panel.addView(panelButton("只开听") { startScript(false) })
        panel.addView(panelButton("转储当前界面") { dumpCurrent() })

        ball = TextView(this).apply {
            text = "番"
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFFC8352B.toInt())
                setStroke(dp(2), 0x55FFFFFF)
            }
        }

        container.addView(panel)
        container.addView(ball, LinearLayout.LayoutParams(dp(54), dp(54)))

        lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(260)
        }
        wm.addView(container, lp)
        attachTouch()
    }

    private fun attachTouch() {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false

        ball.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startX = lp.x
                    startY = lp.y
                    moved = false
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                    if (moved) {
                        lp.x = startX + dx.toInt()
                        lp.y = startY + dy.toInt()
                        try {
                            wm.updateViewLayout(container, lp)
                        } catch (_: Throwable) {
                        }
                    }
                }

                MotionEvent.ACTION_UP -> {
                    if (!moved) togglePanel()
                    v.performClick()
                }
            }
            true
        }
    }

    private fun togglePanel() {
        panel.visibility = if (panel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }

    private fun startScript(full: Boolean) {
        if (running) {
            toast("还在跑，等一下")
            return
        }
        running = true
        panel.visibility = View.GONE
        scope.launch {
            var ok = false
            try {
                val r = Runner(this@OverlayService)
                ok = if (full) r.importAndPlay() else r.playOnly()
            } catch (t: Throwable) {
                Logs.i("异常：${t.message}")
            } finally {
                running = false
            }
            withContext(Dispatchers.Main) {
                toast(if (ok) "完成，可去日志确认" else "失败，去 App 看日志")
            }
        }
    }

    private fun dumpCurrent() {
        panel.visibility = View.GONE
        val s = AccessService.ready()
        if (s == null) {
            toast("无障碍服务没开")
            return
        }
        val text = s.dumpTree()
        try {
            File(filesDir, "dump.txt").writeText(text)
        } catch (_: Throwable) {
        }
        Logs.i("界面已转储到 dump.txt（${text.lineSequence().count()} 行）")
        toast("已写入 dump.txt")
    }

    private fun panelButton(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        setTextColor(Color.WHITE)
        textSize = 13f
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(0xE6222222.toInt())
            setStroke(dp(1), 0x55FFFFFF)
        }
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val CHANNEL = "relay_overlay"
    }
}
