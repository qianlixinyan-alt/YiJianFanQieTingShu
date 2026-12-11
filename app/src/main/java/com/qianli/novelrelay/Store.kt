package com.qianli.novelrelay

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File

/** 偏好设置 + SAF 目录 + 最新 txt 定位 */
object Store {

    private const val PREF = "relay"
    private const val K_TREE = "tree_uri"
    private const val K_READER = "reader_pkg"
    private const val K_LAST = "last_book"
    private const val K_LAST_FILE = "last_file"
    private const val K_LAST_MTIME = "last_mtime"

    const val DEFAULT_READER = "com.dragon.read"

    private fun p(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun treeUri(ctx: Context): Uri? = p(ctx).getString(K_TREE, null)?.let { Uri.parse(it) }

    fun setTreeUri(ctx: Context, uri: Uri) {
        p(ctx).edit().putString(K_TREE, uri.toString()).apply()
        try {
            ctx.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Throwable) {
        }
    }

    fun readerPkg(ctx: Context): String =
        p(ctx).getString(K_READER, DEFAULT_READER)?.takeIf { it.isNotBlank() } ?: DEFAULT_READER

    fun setReaderPkg(ctx: Context, v: String) {
        p(ctx).edit().putString(K_READER, v.trim().ifBlank { DEFAULT_READER }).apply()
    }

    fun lastBook(ctx: Context): String? = p(ctx).getString(K_LAST, null)

    fun setLastBook(ctx: Context, v: String) {
        p(ctx).edit().putString(K_LAST, v).apply()
    }

    /** 上次导入成功的文件名 / 修改时间，用于判断是否重复导入 */
    fun lastFileName(ctx: Context): String? = p(ctx).getString(K_LAST_FILE, null)

    fun lastMtime(ctx: Context): Long = p(ctx).getLong(K_LAST_MTIME, -1L)

    fun markImported(ctx: Context, fileName: String, mtime: Long) {
        p(ctx).edit()
            .putString(K_LAST_FILE, fileName)
            .putLong(K_LAST_MTIME, mtime)
            .apply()
    }

    /** 在授权目录里找到修改时间最新的 txt */
    fun newestTxt(ctx: Context): DocumentFile? {
        val tree = treeUri(ctx) ?: return null
        val dir = DocumentFile.fromTreeUri(ctx, tree) ?: return null
        val files = dir.listFiles().filter {
            it.isFile && it.name?.endsWith(".txt", ignoreCase = true) == true
        }
        if (files.isEmpty()) return null
        return files.maxByOrNull { it.lastModified() }
    }

    /** 复制到自己的缓存，供 FileProvider 直传给番茄 */
    fun copyToShare(ctx: Context, df: DocumentFile): File? {
        val name = df.name ?: return null
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        val out = File(dir, name)
        return try {
            ctx.contentResolver.openInputStream(df.uri)?.use { input ->
                out.outputStream().use { input.copyTo(it) }
            }
            out
        } catch (e: Throwable) {
            Logs.i("复制失败：${e.message}")
            null
        }
    }

    fun shareDir(ctx: Context): File = File(ctx.cacheDir, "share").apply { mkdirs() }
}
