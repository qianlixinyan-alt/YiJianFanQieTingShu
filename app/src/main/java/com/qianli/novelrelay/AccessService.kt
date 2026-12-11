package com.qianli.novelrelay

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 无障碍服务：只做两件事
 * 1. 按「精确文本」找到并点击控件（比坐标稳，番茄改版时只要文案不变就还能用）
 * 2. 注入手势坐标点击（阅读页是自绘的，节点树里没有翻页区，必须走这条路）
 */
class AccessService : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
        Logs.i("无障碍服务已连接")
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        Logs.i("无障碍服务已断开")
        super.onDestroy()
    }

    /**
     * 连带启动：无障碍服务本来就一直在跑，靠它监听前台应用。
     * 一旦 PixEz 到前台就把悬浮球摆出来，用户不必再手动打开本 App。
     */
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg != PIXEZ_PKG || BallManager.alive) return
        if (!android.provider.Settings.canDrawOverlays(this)) {
            Logs.i("检测到 PixEz，但没有悬浮窗权限，跳过显示")
            return
        }
        Logs.i("检测到 PixEz 到前台，自动显示悬浮球")
        BallManager.show(this)
    }

    override fun onInterrupt() = Unit

    fun foregroundPackage(): String? = try {
        rootInActiveWindow?.packageName?.toString()
    } catch (_: Throwable) {
        null
    }

    /**
     * 所有窗口的根节点，活动窗口排第一。
     * Compose 的 ModalBottomSheet / Dialog 都跑在独立窗口里，只查 rootInActiveWindow 会漏掉。
     */
    private fun rootsOrdered(): List<AccessibilityNodeInfo> {
        val list = ArrayList<AccessibilityNodeInfo>()
        val active = try {
            rootInActiveWindow
        } catch (_: Throwable) {
            null
        }
        if (active != null) list.add(active)
        try {
            windows?.forEach { w ->
                val r = try {
                    w.root
                } catch (_: Throwable) {
                    null
                }
                if (r != null && list.none { it == r }) list.add(r)
            }
        } catch (_: Throwable) {
        }
        return list
    }

    /**
     * 递归收集整棵树的节点。
     * 为什么要自己走：findAccessibilityNodeInfosByText 只匹配 text，不匹配 contentDescription，
     * 而 Compose 控件（PixEz）几乎全部把文字放在 contentDescription 里。
     */
    private fun collectAll(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        fun walk(n: AccessibilityNodeInfo?, d: Int) {
            if (n == null || d > 40 || out.size >= 5000) return
            out.add(n)
            for (i in 0 until n.childCount) walk(n.getChild(i), d + 1)
        }
        walk(root, 0)
        return out
    }

    /** 精确匹配 text 或 contentDescription，避免「更多设置」误命中「设置」 */
    fun findExact(text: String): AccessibilityNodeInfo? {
        val want = text.trim()
        for (root in rootsOrdered()) {
            val nodes = try {
                root.findAccessibilityNodeInfosByText(text).orEmpty()
            } catch (_: Throwable) {
                emptyList()
            }
            val fast = nodes.firstOrNull {
                it.text?.toString()?.trim() == want ||
                    it.contentDescription?.toString()?.trim() == want
            }
            if (fast != null) return fast

            val slow = collectAll(root).firstOrNull {
                it.text?.toString()?.trim() == want ||
                    it.contentDescription?.toString()?.trim() == want
            }
            if (slow != null) return slow
        }
        return null
    }

    fun findContains(text: String): AccessibilityNodeInfo? {
        for (root in rootsOrdered()) {
            val nodes = try {
                root.findAccessibilityNodeInfosByText(text).orEmpty()
            } catch (_: Throwable) {
                emptyList()
            }
            nodes.firstOrNull()?.let { return it }

            val slow = collectAll(root).firstOrNull {
                it.text?.toString()?.contains(text) == true ||
                    it.contentDescription?.toString()?.contains(text) == true
            }
            if (slow != null) return slow
        }
        return null
    }

    fun globalBack() {
        try {
            performGlobalAction(GLOBAL_ACTION_BACK)
        } catch (_: Throwable) {
        }
    }

    fun clickExact(text: String): Boolean {
        val n = findExact(text) ?: return false
        if (clickNode(n)) return true
        return tapBounds(n)
    }

    /**
     * 按 viewId 精确点击。番茄的图标按钮没有文字也没有 contentDescription，
     * 只有混淆过的 id（比如书架右上角那个就是 e8i），这是唯一的精确入口。
     */
    fun clickByViewIdSuffix(suffix: String): Boolean {
        val pkg = foregroundPackage() ?: return false
        for (root in rootsOrdered()) {
            val nodes = try {
                root.findAccessibilityNodeInfosByViewId("$pkg:id/$suffix").orEmpty()
            } catch (_: Throwable) {
                emptyList()
            }
            val n = nodes.firstOrNull() ?: continue
            if (clickNode(n) || tapBounds(n)) return true
        }
        return false
    }

    /** 不依赖 clickable，直接按节点屏幕坐标注入点击 */
    fun tapBounds(node: AccessibilityNodeInfo): Boolean {
        val r = android.graphics.Rect()
        node.getBoundsInScreen(r)
        if (r.width() <= 0 || r.height() <= 0) return false
        tap(r.exactCenterX(), r.exactCenterY())
        return true
    }

    fun tapExact(text: String): Boolean {
        val n = findExact(text) ?: return false
        return tapBounds(n)
    }

    /** 节点本身不可点击时，向上找最近的 clickable 祖先 */
    fun clickNode(node: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = node
        var depth = 0
        while (n != null && depth < 8) {
            if (n.isClickable && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            n = n.parent
            depth++
        }
        return false
    }

    fun tapRatio(rx: Float, ry: Float) {
        val dm = resources.displayMetrics
        tap(rx * dm.widthPixels, ry * dm.heightPixels)
    }

    fun tap(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 50)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        try {
            dispatchGesture(gesture, null, null)
        } catch (e: Throwable) {
            Logs.i("手势注入失败：${e.message}")
        }
    }

    private fun root(): AccessibilityNodeInfo? = try {
        rootInActiveWindow
    } catch (_: Throwable) {
        null
    }

    /** 把当前所有窗口的控件树导出，用于校准未知控件的文案 / id / 坐标 */
    fun dumpTree(): String {
        val roots = rootsOrdered()
        if (roots.isEmpty()) return "(拿不到任何窗口)"
        val sb = StringBuilder()
        fun walk(n: AccessibilityNodeInfo?, d: Int) {
            if (n == null || d > 24) return
            repeat(d) { sb.append("  ") }
            sb.append(n.className?.toString()?.substringAfterLast('.') ?: "?")
            n.viewIdResourceName?.let { sb.append(" id=").append(it.substringAfterLast('/')) }
            n.text?.toString()?.takeIf { it.isNotBlank() }?.let { sb.append(" text=").append(it.take(50)) }
            n.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { sb.append(" desc=").append(it.take(50)) }
            if (n.isClickable) sb.append(" [clickable]")
            val r = android.graphics.Rect()
            n.getBoundsInScreen(r)
            sb.append(" @").append(r.centerX()).append(",").append(r.centerY())
            sb.append("\n")
            for (i in 0 until n.childCount) walk(n.getChild(i), d + 1)
        }
        roots.forEachIndexed { idx, root ->
            sb.append("===== 窗口 ").append(idx + 1)
                .append("  pkg=").append(root.packageName)
                .append(" =====\n")
            walk(root, 0)
        }
        return sb.toString()
    }

    companion object {
        /** PixEz 的包名，用来判断"该不该把悬浮球摆出来" */
        const val PIXEZ_PKG = "com.perol.pixez"

        @Volatile
        private var instance: AccessService? = null

        fun ready(): AccessService? = instance
    }
}
