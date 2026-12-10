package com.qianli.novelrelay

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

object Logs {

    private var file: File? = null
    private val lines = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "relay.log")
    }

    @Synchronized
    fun i(msg: String) {
        val line = "${fmt.format(Date())}  $msg"
        lines.addLast(line)
        while (lines.size > 400) lines.removeFirst()
        try {
            file?.appendText(line + "\n")
        } catch (_: Throwable) {
        }
    }

    @Synchronized
    fun clear() {
        lines.clear()
        try {
            file?.writeText("")
        } catch (_: Throwable) {
        }
    }

    @Synchronized
    fun tail(): String = lines.joinToString("\n")
}
