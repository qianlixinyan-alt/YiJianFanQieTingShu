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

/**
 * 悬浮球 + 面板，用两个独立的 overlay 窗口。
 * 分开是因为 WRAP_CONTENT 的单个窗口在切换子 View 显隐时不会重算尺寸，
 * 面板会被裁掉，表现成"点了没反应"。
 */
class OverlayService : Service() {

    private lateinit var wm: WindowManager
    private lateinit var ball: TextView
    private lateinit var ballLp: WindowManager.LayoutParams
    private lateinit var panel: LinearLayout
    private lateinit var panelLp: WindowManager.LayoutParams

    private var panelShown = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Logs.init(this)
        Crash.install(this)
        startForegroundCompat()
        wm = getSystemService(WindowManager::class.java)
        buildBall()
        buildPanel()
        Logs.i("悬浮球已启动")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        scope.cancel()
        hidePanel()
        try {
            wm.removeView(ball)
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

    private fun buildBall() {
        ball = TextView(this).apply {
            text = "番"
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFFC8352B.toInt())
                setStroke(dp(2), 0x66FFFFFF)
            }
        }
        ballLp = WindowManager.LayoutParams(
            dp(56), dp(56),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(20)
            y = dp(760)
        }
        wm.addView(ball, ballLp)
        attachTouch()
    }

    private fun buildPanel() {
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        panel.addView(panelButton("导出并开听") { startScript("export") })
        panel.addView(panelButton("导入并开听") { startScript("import") })
        panel.addView(panelButton("只开听") { startScript("play") })
        panel.addView(panelButton("转储当前界面") { dumpCurrent() })

        panelLp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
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
                    startX = ballLp.x
                    startY = ballLp.y
                    moved = false
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (abs(dx) > dp(14) || abs(dy) > dp(14)) moved = true
                    if (moved) {
                        ballLp.x = startX + dx.toInt()
                        ballLp.y = startY + dy.toInt()
                        hidePanel()
                        try {
                            wm.updateViewLayout(ball, ballLp)
                        } catch (_: Throwable) {
                        }
                    }
                }

                MotionEvent.ACTION_UP -> {
                    Logs.i("球被点击 moved=$moved dx=${(e.rawX - downX).toInt()} dy=${(e.rawY - downY).toInt()}")
                    if (!moved) togglePanel()
                    v.performClick()
                }
            }
            true
        }
    }

    private fun togglePanel() {
        if (panelShown) {
            hidePanel()
            return
        }
        panelLp.x = ballLp.x + dp(64)
        panelLp.y = ballLp.y
        try {
            wm.addView(panel, panelLp)
            panelShown = true
            Logs.i("面板已展开")
        } catch (t: Throwable) {
            Logs.i("面板展开失败：${t.message}")
        }
    }

    private fun hidePanel() {
        if (!panelShown) return
        try {
            wm.removeView(panel)
        } catch (_: Throwable) {
        }
        panelShown = false
    }

    private fun panelButton(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        setTextColor(Color.WHITE)
        textSize = 13f
        gravity = Gravity.CENTER
        setPadding(dp(14), dp(9), dp(14), dp(9))
        background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(0xE6222222.toInt())
            setStroke(dp(1), 0x66FFFFFF)
        }
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) }
    }

    private fun startScript(mode: String) {
        if (running) {
            toast("还在跑，等一下")
            return
        }
        running = true
        hidePanel()
        Logs.i("—— 开始执行：$mode")
        scope.launch {
            var ok = false
            try {
                val r = Runner(this@OverlayService)
                ok = when (mode) {
                    "export" -> r.exportAndPlay()
                    "import" -> r.importAndPlay()
                    else -> r.playOnly()
                }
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
        hidePanel()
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

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val CHANNEL = "relay_overlay"
    }
}
