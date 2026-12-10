package com.qianli.novelrelay

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 把未捕获异常写到 crash.log，App 下次启动后可以在「看日志」里读到 */
object Crash {

    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    @Volatile
    private var installed = false

    fun install(ctx: Context) {
        if (installed) return
        installed = true
        val appCtx = ctx.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                File(appCtx.filesDir, "crash.log").appendText(
                    "\n===== ${fmt.format(Date())} thread=${t.name} =====\n" +
                        e.stackTraceToString() + "\n"
                )
            } catch (_: Throwable) {
            }
            if (prev != null) {
                prev.uncaughtException(t, e)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }
}
