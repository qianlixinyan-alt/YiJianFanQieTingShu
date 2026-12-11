package com.qianli.novelrelay

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

class MainActivity : Activity() {

    private val reqDir = 1001
    private val reqNotif = 1002

    private lateinit var rowsBox: LinearLayout
    private lateinit var logView: TextView
    private val rowTexts = HashMap<String, TextView>()
    private val rowButtons = HashMap<String, Button>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Logs.init(this)
        Crash.install(this)
        setContentView(buildUi())
        askNotifIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        // 有 WRITE_SECURE_SETTINGS 的话，发现无障碍被系统关掉就自动写回去
        if (!Perms.isAccessibilityOn(this) && AccessibilityFix.canWrite(this)) {
            if (AccessibilityFix.enable(this)) {
                toast("无障碍服务已自动恢复")
            }
        }
        autoStartBall()
        refresh()
        showLog(readLogs())
    }

    /** 权限齐了就把悬浮球直接摆出来，不用再点「启动」 */
    private fun autoStartBall() {
        if (BallManager.alive) return
        if (!Perms.canOverlay(this) || !Perms.isAccessibilityOn(this)) return
        try {
            startForegroundService(Intent(this, OverlayService::class.java))
            Logs.i("权限已齐，自动启动悬浮球")
        } catch (t: Throwable) {
            Logs.i("自动启动悬浮球失败：${t.message}")
        }
    }

    private fun buildUi(): ScrollView {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(24))
        }
        root.addView(TextView(this).apply {
            text = "番茄一键听书"
            textSize = 22f
            setTextColor(0xFF1B1B1B.toInt())
        })
        root.addView(TextView(this).apply {
            text = "打开 PixEz 会自动出现悬浮球，点它即导出并开始朗读"
            textSize = 13f
            setTextColor(0xFF777777.toInt())
            setPadding(0, dp(4), 0, dp(14))
        })

        rowsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(rowsBox)

        addRow("overlay", "悬浮窗权限", "去开启") {
            startSafe(Perms.overlayIntent(this))
        }
        addRow("acc", "无障碍服务", "去开启") {
            startSafe(Perms.accessibilityIntent())
        }
        addRow("battery", "电池优化", "去设置") {
            startSafe(Perms.batteryIntent(this))
        }
        addRow("dir", "小说目录", "选择") { pickDirectory() }
        addRow("pkg", "番茄包名", "修改") { editReaderPkg() }
        addRow("ball", "悬浮球", "启动") { toggleBall() }
        addRow("accfix", "无障碍自恢复", "说明") { showGrantHelp() }

        root.addView(TextView(this).apply {
            text = "调试"
            textSize = 13f
            setTextColor(0xFF999999.toInt())
            setPadding(0, dp(18), 0, dp(6))
        })
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(Button(this).apply {
            text = "看转储"
            setOnClickListener { showDump() }
        })
        row2.addView(Button(this).apply {
            text = "清空日志"
            setOnClickListener {
                Logs.clear()
                try {
                    File(filesDir, "crash.log").delete()
                    File(filesDir, "relay.log").delete()
                } catch (_: Throwable) {
                }
                showLog("")
            }
        })
        row2.addView(Button(this).apply {
            text = "复制日志"
            setOnClickListener { copyLogs() }
        })
        root.addView(row2)

        root.addView(TextView(this).apply {
            text = "日志"
            textSize = 13f
            setTextColor(0xFF999999.toInt())
            setPadding(0, dp(18), 0, dp(6))
        })
        val logBox = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(240)
            )
            setBackgroundColor(0xFFF4F4F4.toInt())
        }
        logView = TextView(this).apply {
            textSize = 11f
            setTextColor(0xFF333333.toInt())
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        logBox.addView(logView)
        root.addView(logBox)

        root.addView(TextView(this).apply {
            text = "HyperOS 额外要做：应用信息 → 省电策略选「无限制」，并在多任务里锁住卡片。否则锁屏一段时间悬浮球会被清掉。"
            textSize = 11f
            setTextColor(0xFF999999.toInt())
            setPadding(0, dp(14), 0, 0)
        })

        return ScrollView(this).apply { addView(root) }
    }

    private fun addRow(key: String, label: String, actionLabel: String, action: () -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val t = TextView(this).apply {
            textSize = 15f
            setTextColor(0xFF222222.toInt())
        }
        row.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val btn = Button(this).apply {
            text = actionLabel
            textSize = 12f
            setOnClickListener { action() }
        }
        row.addView(btn)
        rowButtons[key] = btn
        rowTexts[key] = t
        rowsBox.addView(row)
    }

    private fun refresh() {
        rowTexts["overlay"]?.text = "悬浮窗权限　${if (Perms.canOverlay(this)) "✓ 已授权" else "✗ 未授权"}"
        rowTexts["acc"]?.text = "无障碍服务　${if (Perms.isAccessibilityOn(this)) "✓ 已开启" else "✗ 未开启"}"
        rowTexts["battery"]?.text = "电池优化　${if (Perms.isBatteryIgnored(this)) "✓ 已忽略" else "✗ 未忽略"}"
        val seg = Store.treeUri(this)?.lastPathSegment?.substringAfterLast(':')
        rowTexts["dir"]?.text = "小说目录　${seg ?: "✗ 未选择"}"
        rowTexts["pkg"]?.text = "番茄包名　${Store.readerPkg(this)}"
        rowTexts["ball"]?.text = "悬浮球　${if (BallManager.alive) "✓ 显示中" else "✗ 未显示（打开 PixEz 会自动出现）"}"
        rowButtons["ball"]?.text = if (BallManager.alive) "停止" else "启动"
        rowTexts["accfix"]?.text =
            "无障碍自恢复　${if (AccessibilityFix.canWrite(this)) "✓ 已授权" else "✗ 未授权"}"
    }

    private fun pickDirectory() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
        }
        try {
            startActivityForResult(i, reqDir)
        } catch (e: Throwable) {
            toast("打不开目录选择器：${e.message}")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == reqDir && resultCode == RESULT_OK) {
            data?.data?.let {
                Store.setTreeUri(this, it)
                Logs.i("已选择目录：$it")
            }
            refresh()
        }
    }

    private fun editReaderPkg() {
        val input = android.widget.EditText(this).apply {
            setText(Store.readerPkg(this@MainActivity))
            hint = "com.dragon.read"
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("番茄小说包名")
            .setView(input)
            .setPositiveButton("保存") { _, _ ->
                Store.setReaderPkg(this, input.text.toString())
                refresh()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showGrantHelp() {
        val granted = AccessibilityFix.canWrite(this)
        val msg = if (granted) {
            "已授权。以后无障碍服务被系统关掉时，打开本 App 会自动写回去。"
        } else {
            "安卓不允许应用自己开启无障碍服务，必须用 adb 一次性授权：\n\n" +
                AccessibilityFix.grantCommand() + "\n\n" +
                "授权后本 App 就能自己恢复被系统关掉的无障碍服务。\n\n" +
                "没电脑的话，也可以在平板上装 LADB（本地 adb），用无线调试连上后执行上面这条命令。"
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("无障碍自恢复")
            .setMessage(msg)
            .setPositiveButton("知道了", null)
            .apply {
                if (!granted) {
                    setNeutralButton("复制命令") { _, _ ->
                        copyText(AccessibilityFix.grantCommand())
                    }
                }
            }
            .show()
    }

    private fun copyText(text: String) {
        try {
            val cm = getSystemService(android.content.ClipboardManager::class.java)
            cm.setPrimaryClip(android.content.ClipData.newPlainText("cmd", text))
            toast("已复制")
        } catch (_: Throwable) {
        }
    }

    private fun toggleBall() {
        if (BallManager.alive) {
            stopService(Intent(this, OverlayService::class.java))
            BallManager.hide()
            toast("悬浮球已停止")
        } else {
            startOverlay()
        }
        refresh()
    }

    private fun startOverlay() {
        if (!Perms.canOverlay(this)) {
            toast("先给悬浮窗权限")
            startSafe(Perms.overlayIntent(this))
            return
        }
        if (!Perms.isAccessibilityOn(this)) {
            toast("先把无障碍服务打开")
            startSafe(Perms.accessibilityIntent())
            return
        }
        startForegroundService(Intent(this, OverlayService::class.java))
        toast("悬浮球已启动")
    }

    /** 从磁盘读日志：relay.log 是运行记录，crash.log 是崩溃堆栈 */
    private fun readLogs(): String {
        val sb = StringBuilder()
        val relay = File(filesDir, "relay.log")
        if (relay.exists()) {
            sb.append(relay.readTextSafely().takeLast(6000))
        }
        val crash = File(filesDir, "crash.log")
        if (crash.exists()) {
            sb.append("\n\n========== 崩溃堆栈 ==========\n")
            sb.append(crash.readTextSafely().takeLast(6000))
        }
        return sb.toString()
    }

    private fun File.readTextSafely(): String = try {
        readText()
    } catch (e: Throwable) {
        "读取失败：${e.message}"
    }

    private fun copyLogs() {
        val sb = StringBuilder()
        sb.append("===== relay.log =====\n").append(fileTail("relay.log", 6000, fromEnd = true))
        sb.append("\n\n===== crash.log =====\n").append(fileTail("crash.log", 4000, fromEnd = true))
        sb.append("\n\n===== dump.txt =====\n").append(fileTail("dump.txt", 30000, fromEnd = false))
        val text = sb.toString()
        try {
            val cm = getSystemService(android.content.ClipboardManager::class.java)
            cm.setPrimaryClip(android.content.ClipData.newPlainText("relaylog", text))
            toast("已复制 ${text.length} 字（含转储）")
        } catch (e: Throwable) {
            toast("复制失败：${e.message}")
        }
    }

    private fun fileTail(name: String, limit: Int, fromEnd: Boolean): String {
        val f = File(filesDir, name)
        if (!f.exists()) return "(无 $name)"
        val t = f.readTextSafely()
        if (t.length <= limit) return t
        return if (fromEnd) t.takeLast(limit) else t.take(limit)
    }

    private fun showDump() {
        val f = File(filesDir, "dump.txt")
        if (!f.exists()) {
            toast("还没有转储。先在悬浮球上点「转储当前界面」")
            return
        }
        val text = try {
            f.readText()
        } catch (e: Throwable) {
            "读取失败：${e.message}"
        }
        showLog(text.take(20000))
    }

    private fun showLog(text: String) {
        logView.text = text.ifBlank { "(暂无日志)" }
    }

    private fun askNotifIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            try {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), reqNotif)
            } catch (_: Throwable) {
            }
        }
    }

    private fun startSafe(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: Throwable) {
            toast("打不开设置页：${e.message}")
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
