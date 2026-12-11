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
 * 悬浮球。
 * 单击 = 直接跑「导出并开听」，没有二级菜单。
 * 长按（不移动、按住 ≥600ms）= 把当前所有窗口的控件树转储到 dump.txt，排查用。
 */
class OverlayService : Service() {

    private lateinit var wm: WindowManager
    private lateinit var ball: TextView
    private lateinit var ballLp: WindowManager.LayoutParams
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
        Logs.i("悬浮球已启动")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        scope.cancel()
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
            .setContentTitle("番茄一键听书运行中")
            .setContentText("点悬浮球 = 导出并开听")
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

    private fun attachTouch() {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        var downTime = 0L

        ball.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startX = ballLp.x
                    startY = ballLp.y
                    moved = false
                    downTime = System.currentTimeMillis()
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (abs(dx) > dp(14) || abs(dy) > dp(14)) moved = true
                    if (moved) {
                        ballLp.x = startX + dx.toInt()
                        ballLp.y = startY + dy.toInt()
                        try {
                            wm.updateViewLayout(ball, ballLp)
                        } catch (_: Throwable) {
                        }
                    }
                }

                MotionEvent.ACTION_UP -> {
                    val held = System.currentTimeMillis() - downTime
                    Logs.i("球被点击 moved=$moved 持续=${held}ms")
                    if (!moved) {
                        if (held >= 600) {
                            dumpCurrent()
                        } else {
                            startScript()
                        }
                    }
                    v.performClick()
                }
            }
            true
        }
    }

    private fun startScript() {
        if (running) {
            toast("还在跑，等一下")
            return
        }
        running = true
        Logs.i("—— 开始执行：导出并开听")
        scope.launch {
            var ok = false
            try {
                ok = Runner(this@OverlayService).exportAndPlay()
            } catch (t: Throwable) {
                Logs.i("异常：${t.message}")
            } finally {
                running = false
            }
            withContext(Dispatchers.Main) {
                toast(if (ok) "已开始朗读" else "失败，去 App 看日志")
            }
        }
    }

    private fun dumpCurrent() {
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
