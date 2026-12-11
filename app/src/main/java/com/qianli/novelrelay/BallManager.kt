package com.qianli.novelrelay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

/**
 * 悬浮球本体。
 * 单独抽出来是因为它可以由两个地方拉起：
 * 1. 无障碍服务检测到 PixEz 到前台时（连带启动，不用手动开 App）
 * 2. 前台服务 OverlayService（手动启动那条路）
 */
object BallManager {

    private var appCtx: Context? = null
    private var wm: WindowManager? = null
    private var ball: TextView? = null
    private var ballLp: WindowManager.LayoutParams? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var running = false

    @Volatile
    var alive = false

    private var hideJob: Job? = null

    /** 回到 PixEz 时取消收球计时 */
    fun cancelHide() {
        hideJob?.cancel()
        hideJob = null
    }

    /** 离开 PixEz 后延迟收球；脚本正在跑时不收 */
    fun scheduleHide(context: Context, delayMs: Long) {
        if (hideJob != null) return
        hideJob = scope.launch {
            delay(delayMs)
            if (!running) {
                Logs.i("离开 PixEz 超过 ${delayMs / 1000} 秒，收起悬浮球")
                hide()
                try {
                    context.applicationContext.stopService(
                        android.content.Intent(context.applicationContext, OverlayService::class.java)
                    )
                } catch (_: Throwable) {
                }
            }
            hideJob = null
        }
    }

    fun show(context: Context) {
        if (alive) return
        val app = context.applicationContext
        appCtx = app
        val w = app.getSystemService(WindowManager::class.java)
        if (w == null) {
            Logs.i("拿不到 WindowManager")
            return
        }
        val b = TextView(app).apply {
            text = "番"
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFFC8352B.toInt())
                setStroke(dp(app, 2), 0x66FFFFFF)
            }
        }
        val p = WindowManager.LayoutParams(
            dp(app, 56), dp(app, 56),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(app, 20)
            y = dp(app, 760)
        }
        try {
            w.addView(b, p)
        } catch (t: Throwable) {
            Logs.i("悬浮球显示失败：${t.message}")
            return
        }
        wm = w
        ball = b
        ballLp = p
        alive = true
        attachTouch(app)
        Logs.i("悬浮球已显示")
    }

    fun hide() {
        val w = wm ?: return
        val b = ball ?: return
        try {
            w.removeView(b)
        } catch (_: Throwable) {
        }
        alive = false
        ball = null
        Logs.i("悬浮球已移除")
    }

    private fun attachTouch(context: Context) {
        val b = ball ?: return
        val p = ballLp ?: return
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        var downTime = 0L

        b.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startX = p.x
                    startY = p.y
                    moved = false
                    downTime = System.currentTimeMillis()
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (abs(dx) > dp(context, 14) || abs(dy) > dp(context, 14)) moved = true
                    if (moved) {
                        p.x = startX + dx.toInt()
                        p.y = startY + dy.toInt()
                        try {
                            wm?.updateViewLayout(v, p)
                        } catch (_: Throwable) {
                        }
                    }
                }

                MotionEvent.ACTION_UP -> {
                    val held = System.currentTimeMillis() - downTime
                    Logs.i("球被点击 moved=$moved 持续=${held}ms")
                    if (!moved) {
                        if (held >= 600) dumpCurrent(context) else startScript(context)
                    }
                    v.performClick()
                }
            }
            true
        }
    }

    private fun startScript(context: Context) {
        if (running) {
            toast(context, "还在跑，等一下")
            return
        }
        running = true
        Logs.i("—— 开始执行：导出并开听")
        scope.launch {
            var ok = false
            try {
                ok = Runner(context).exportAndPlay()
            } catch (t: Throwable) {
                Logs.i("异常：${t.message}")
            } finally {
                running = false
            }
            withContext(Dispatchers.Main) {
                toast(context, if (ok) "已开始朗读" else "失败，去 App 看日志")
            }
        }
    }

    private fun dumpCurrent(context: Context) {
        val s = AccessService.ready()
        if (s == null) {
            toast(context, "无障碍服务没开")
            return
        }
        val text = s.dumpTree()
        try {
            File(context.filesDir, "dump.txt").writeText(text)
        } catch (_: Throwable) {
        }
        Logs.i("界面已转储到 dump.txt（${text.lineSequence().count()} 行）")
        toast(context, "已写入 dump.txt")
    }

    private fun toast(context: Context, msg: String) {
        try {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        } catch (_: Throwable) {
        }
    }

    private fun dp(context: Context, v: Int): Int =
        (v * context.resources.displayMetrics.density).toInt()
}
