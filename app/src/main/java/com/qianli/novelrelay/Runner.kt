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

    /** 书架右上角那个 ⋯：没有文字也没有描述，只有 id=e8i，备用比例坐标 0.956,0.0365 */
    private suspend fun clickMore(): Boolean {
        val byId = await(4000) { AccessService.ready()?.clickByViewIdSuffix("e8i") == true }
        if (byId) {
            Logs.i("✓ 点击右上角「更多」（viewId=e8i）")
            return true
        }
        Logs.i("· viewId 未命中，按比例坐标点右上角")
        AccessService.ready()?.tapRatio(0.956f, 0.0365f)
        delay(1100)
        return true
    }

    /** 是否停在番茄的书架/主页面（底部有「书城」），用来判断导入后有没有自动打开书 */
    private fun onShelf(): Boolean {
        val s = AccessService.ready() ?: return false
        return s.findExact("书城") != null
    }

    // ---------------- PixEz 导出 ----------------

    /**
     * PixEz 首页/推荐流的特征：底部导航按钮的 desc 带「第 N 个标签，共 5 个」，
     * 或者页面上还有下拉刷新头。小说页面没有这两样。
     */
    private fun isPixezFeed(): Boolean {
        val s = AccessService.ready() ?: return false
        return s.findContains("标签，共 5 个") != null || s.findContains("Pull to load") != null
    }

    /** 点右上角那个按钮弹面板。PixEz 阅读页点屏幕中心没有任何反应，所以不走那条路。 */
    private suspend fun openExportMenu(): Boolean {
        val s = AccessService.ready() ?: return false
        Logs.i("· 点右上角按钮 (0.9667, 0.0451)")
        s.tapRatio(0.9667f, 0.0451f)
        delay(1500)
        if (await(4000) { AccessService.ready()?.findExact("导出") != null }) {
            Logs.i("✓ 菜单已弹出")
            return true
        }
        Logs.i("✗ 没出现「导出」，转储现场")
        saveDump()
        return false
    }



    private fun saveDump() {
        val s = AccessService.ready() ?: return
        try {
            java.io.File(ctx.filesDir, "dump.txt").writeText(s.dumpTree())
            Logs.i("界面已写入 dump.txt（点 App 里「复制日志」即可带出来）")
        } catch (t: Throwable) {
            Logs.i("转储失败：${t.message}")
        }
    }

    /** 等新文件落盘：保存对话框点完「保存」后文件是异步写的，不能立刻读 */
    private suspend fun waitNewFile(beforeM: Long, beforeN: String?, timeoutMs: Long): Boolean {
        val ok = await(timeoutMs) {
            val f = Store.newestTxt(ctx) ?: return@await false
            f.lastModified() > beforeM || f.name != beforeN
        }
        val now = Store.newestTxt(ctx)
        Logs.i(if (ok) "✓ 新文件已落盘：${now?.name}" else "✗ 等不到新文件，当前最新=${now?.name}")
        return ok
    }

    /**
     * 从 PixEz 当前页导出 → 等落盘 → 接着走番茄的导入并开听。
     * 前置条件：PixEz 停在那本小说的页面（脚本没法知道你要导哪本）。
     */
    suspend fun exportAndPlay(): Boolean {
        val s = AccessService.ready()
        if (s == null) {
            Logs.i("✗ 无障碍服务未连接")
            return false
        }
        Logs.i("—— 前台包名=${s.foregroundPackage()}")
        if (isPixezFeed()) {
            Logs.i("✗ 现在停在 PixEz 首页推荐流，顶部没有导出按钮")
            Logs.i("✗ 请先点开那本小说，进到小说页面，再点「导出并开听」")
            return false
        }
        if (Store.treeUri(ctx) == null) {
            Logs.i("✗ 还没选小说目录，导出后无法定位文件")
            return false
        }
        val before = Store.newestTxt(ctx)
        val beforeM = before?.lastModified() ?: 0L
        val beforeN = before?.name
        Logs.i("—— 导出前最新文件：$beforeN")

        if (!openExportMenu()) return false
        if (!clickText("导出", 6000)) return false
        delay(1500)
        if (!clickText("保存", 9000)) {
            Logs.i("✗ 保存对话框里没找到「保存」")
            return false
        }
        if (!waitNewFile(beforeM, beforeN, 40000)) return false
        return importAndPlay()
    }

    // ---------------- 首选取路：直接用文件本身的 URI 交给番茄 ----------------

    /**
     * 番茄的「从本机导入」接收的就是 externalstorage.documents 的 URI，
     * 所以把文件自己的 URI 用 ACTION_VIEW 发过去，番茄一定能读。
     * 比走 FileProvider 可靠，而且省掉「书架→⋯→导入图书→从本机导入」五步。
     */
    private suspend fun tryOpenWithFile(): Boolean {
        val f = Store.newestTxt(ctx) ?: return false
        val uri = f.uri
        val pkg = Store.readerPkg(ctx)
        try {
            ctx.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Throwable) {
        }

        val i = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "text/plain")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            clipData = android.content.ClipData.newRawUri("", uri)
        }
        return try {
            ctx.startActivity(i)
            var ok = await(4000) { AccessService.ready()?.foregroundPackage() == pkg }
            if (!ok) {
                Logs.i("· 没直接进番茄，看看是不是弹了「打开方式」")
                ok = clickAppInChooser(pkg)
            }
            Logs.i(if (ok) "✓ 番茄已接管文件（直开）" else "· 直开失败")
            ok
        } catch (e: Throwable) {
            Logs.i("· 直开不可用：${e.message}")
            false
        }
    }

    /** 系统弹「打开方式」选择器时，点番茄那一项 */
    private suspend fun clickAppInChooser(pkg: String): Boolean {
        val s = AccessService.ready() ?: return false
        val hit = await(3000) {
            val svc = AccessService.ready() ?: return@await false
            svc.clickExact("番茄免费小说") || svc.clickExact("番茄小说")
        }
        if (hit) {
            delay(2500)
            return AccessService.ready()?.foregroundPackage() == pkg
        }
        val n = AccessService.ready()?.findContains("番茄") ?: return false
        Logs.i("· 按包含「番茄」的节点点击")
        return AccessService.ready()?.tapBounds(n) == true
    }

    // ---------------- 兜底：复制到自己缓存再用 FileProvider ----------------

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

    /**
     * 阅读页 → 唤出工具栏 → 点右侧那个圆形「听」按钮。
     * 注意：「设置」里的「开启自动阅读」是自动翻页，不是听书，别点。
     */
    suspend fun playSteps(): Boolean {
        val s = AccessService.ready()
        if (s == null) {
            Logs.i("✗ 无障碍服务未连接")
            return false
        }
        if (s.findExact("目录") == null) {
            Logs.i("· 点击屏幕中心唤出工具栏")
            s.tapRatio(0.5f, 0.5f)
            delay(1000)
        }

        if (await(3000) { AccessService.ready()?.clickExact("听书") == true }) {
            Logs.i("✓ 点击「听书」")
        } else if (await(2000) { AccessService.ready()?.clickExact("听") == true }) {
            Logs.i("✓ 点击「听」")
        } else if (s.tapRightFloatingButton()) {
            Logs.i("✓ 点击右侧浮动按钮（几何定位）")
        } else {
            Logs.i("· 几何定位也没找到，按比例坐标兜底 (0.966, 0.787)")
            s.tapRatio(0.966f, 0.787f)
        }
        delay(1800)

        val panel = await(3000) {
            val svc = AccessService.ready() ?: return@await false
            svc.findContains("倍速") != null || svc.findContains("语速") != null ||
                svc.findContains("定时") != null || svc.findContains("暂停") != null
        }
        Logs.i(if (panel) "✓ 听书面板已出现" else "· 没检测到听书面板，请人工确认是否开始朗读")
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
        val mtime = f.lastModified()
        Logs.i("—— 目标：$fileName")

        // 去重：文件名和修改时间都没变，说明还是上次导进番茄的那一本，不重复导入
        if (Store.lastFileName(ctx) == fileName && Store.lastMtime(ctx) == mtime) {
            Logs.i("· 文件没变，跳过导入，直接去番茄打开这本书开听")
            Store.setLastBook(ctx, bookName)
            return playOnly()
        }

        if (tryOpenWithFile()) {
            Store.setLastBook(ctx, bookName)
            Store.markImported(ctx, fileName, mtime)
            return playSteps()
        }

        if (tryDirectShare()) {
            Store.setLastBook(ctx, bookName)
            Store.markImported(ctx, fileName, mtime)
            return playSteps()
        }

        if (!launchReader()) return false
        if (!waitReader(12000)) return false
        delay(1400)

        Logs.i("—— 走导入流程")
        clickText("书架", 4000)
        delay(1000)
        if (!clickMore()) return false
        delay(1100)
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

        if (onShelf()) {
            Logs.i("· 导入后停在书架，准备打开新书")
            if (!clickText(bookName, 5000)) {
                Logs.i("· 没直接命中书名，切「本地书」再试")
                clickText("本地书", 5000)
                delay(1400)
                if (!clickText(bookName, 7000)) {
                    Logs.i("✗ 书架上找不到「$bookName」，书名可能和文件名不一致")
                    return false
                }
            }
            delay(2200)
        } else {
            Logs.i("· 番茄已自动打开该书，直接进入开听")
        }
        Store.setLastBook(ctx, bookName)
        Store.markImported(ctx, fileName, mtime)
        return playSteps()
    }
}
