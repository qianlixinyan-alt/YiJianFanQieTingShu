package com.qianli.novelrelay

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay

/**
 * 脚本执行器。每个动作都有明确的成功条件，失败会落到日志里，能看出卡在第几步。
 */
class Runner(private val ctx: Context) {

    private val readerPkg: String get() = Store.readerPkg(ctx)

    // ---------------- 基础工具 ----------------

    private suspend fun await(timeoutMs: Long, cond: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            if (cond()) return true
            delay(200)
        }
        return false
    }

    private suspend fun clickText(text: String, timeoutMs: Long = 6000): Boolean {
        val ok = await(timeoutMs) { AccessService.ready()?.clickExact(text) == true }
        Logs.i(if (ok) "✓ 点击「$text」" else "✗ 找不到「$text」")
        return ok
    }

    private suspend fun waitReader(timeoutMs: Long = 12000): Boolean {
        val ok = await(timeoutMs) { AccessService.ready()?.foregroundPackage() == readerPkg }
        Logs.i(if (ok) "✓ 番茄在前台" else "✗ 番茄未到前台，当前=${AccessService.ready()?.foregroundPackage()}")
        return ok
    }

    private fun launchReader(): Boolean {
        val i = ctx.packageManager.getLaunchIntentForPackage(readerPkg)
        if (i == null) {
            Logs.i("✗ 找不到 $readerPkg 的启动入口，检查包名或 <queries> 声明")
            return false
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            ctx.startActivity(i)
            Logs.i("✓ 已拉起 $readerPkg")
            true
        } catch (e: Throwable) {
            Logs.i("✗ 拉起失败：${e.message}")
            false
        }
    }

    /** 文本优先，文本找不到就退回坐标 */
    private suspend fun clickByTextOrTap(
        texts: List<String>, rx: Float, ry: Float, label: String
    ): Boolean {
        val ok = await(5000) {
            val s = AccessService.ready() ?: return@await false
            texts.any { s.clickExact(it) }
        }
        if (ok) {
            Logs.i("✓ 点击「$label」（文本命中）")
            return true
        }
        Logs.i("· 文本未命中，改用坐标点「$label」")
        AccessService.ready()?.tapRatio(rx, ry)
        delay(900)
        return true
    }

    // ---------------- 捷径：把文件直接扔给番茄 ----------------

    private suspend fun tryDirectShare(): Boolean {
        val f = Store.newestTxt(ctx) ?: return false
        val copy = Store.copyToShare(ctx, f) ?: return false
        val uri = try {
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", copy)
        } catch (e: Throwable) {
            Logs.i("· FileProvider 生成失败：${e.message}")
            return false
        }
        val i = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "text/plain")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            setPackage(readerPkg)
        }
        return try {
            ctx.startActivity(i)
            val ok = await(7000) { AccessService.ready()?.foregroundPackage() == readerPkg }
            Logs.i(if (ok) "✓ 直传成功，番茄已接管文件" else "· 直传未被接收，走降级流程")
            ok
        } catch (e: Throwable) {
            Logs.i("· 直传不可用：${e.message}")
            false
        }
    }

    // ---------------- 开听 ----------------

    /** 阅读页 → 唤出工具栏 → 设置 → 开启自动阅读 */
    suspend fun playSteps(): Boolean {
        val s = AccessService.ready()
        if (s == null) {
            Logs.i("✗ 无障碍服务未连接")
            return false
        }
        if (s.findExact("目录") == null) {
            Logs.i("· 点击屏幕中心唤出工具栏")
            s.tapRatio(0.5f, 0.5f)
            delay(900)
        }
        if (!clickText("设置", 6000)) return false
        delay(700)
        if (!clickText("开启自动阅读", 6000)) return false
        delay(900)
        Logs.i("✓ 已点开「开启自动阅读」")
        return true
    }

    // ---------------- 只开听（日常高频路径） ----------------

    suspend fun playOnly(): Boolean {
        val s = AccessService.ready()
        if (s == null) {
            Logs.i("✗ 无障碍服务未连接")
            return false
        }
        if (s.foregroundPackage() != readerPkg) {
            if (!launchReader()) return false
            if (!waitReader(12000)) return false
            delay(1200)
            val last = Store.lastBook(ctx)
            if (last != null && clickText(last, 4000)) {
                delay(2000)
            } else {
                Logs.i("· 没点中上次那本，按「已在阅读页」继续")
            }
        }
        return playSteps()
    }

    // ---------------- 完整导入并开听 ----------------

    suspend fun importAndPlay(): Boolean {
        val s = AccessService.ready()
        if (s == null) {
            Logs.i("✗ 无障碍服务未连接")
            return false
        }
        val f = Store.newestTxt(ctx)
        if (f == null) {
            Logs.i("✗ 没读到 txt。检查：是否已选「小说」目录、目录里有没有 .txt")
            return false
        }
        val fileName = f.name ?: return false
        val bookName = fileName.removeSuffix(".txt").removeSuffix(".TXT")
        Logs.i("—— 目标：$fileName")

        if (tryDirectShare()) {
            Store.setLastBook(ctx, bookName)
            return playSteps()
        }

        if (!launchReader()) return false
        if (!waitReader(12000)) return false
        delay(1400)

        Logs.i("—— 走导入流程")
        clickText("书架", 4000)
        delay(1000)
        clickByTextOrTap(listOf("更多", "菜单", "⋯"), 0.965f, 0.03f, "顶部右侧更多")
        delay(1000)
        if (!clickText("导入图书", 6000)) return false
        delay(900)
        if (!clickText("从本机导入", 6000)) return false

        Logs.i("· 等待系统文件选择器出现 $fileName")
        if (!clickText(fileName, 15000)) {
            Logs.i("✗ 选择器里看不到这个文件：可能没落在「最近」，或目录选错了")
            return false
        }

        if (!waitReader(30000)) return false
        delay(3500)

        if (!clickText(bookName, 5000)) {
            Logs.i("· 书架上没直接点中书名，切「本地书」再试")
            clickText("本地书", 5000)
            delay(1300)
            if (!clickText(bookName, 7000)) return false
        }
        delay(2200)
        Store.setLastBook(ctx, bookName)
        return playSteps()
    }
}
