package com.aken.xiachufang.webview.backup

import android.content.Context
import android.util.AtomicFile
import com.aken.xiachufang.webview.bookmarks.Bookmarks
import com.aken.xiachufang.webview.sites.SiteProfile
import com.aken.xiachufang.webview.userscripts.UserScripts
import java.io.File
import java.io.FileNotFoundException

class LibraryStore(context: Context, private val site: SiteProfile) {
    val format = LibraryFormat(site)
    private val file = AtomicFile(File(context.filesDir, "libraries.json"))
    private val initial = runCatching {
        try {
            format.decodeState(file.readFully().toString(Charsets.UTF_8))
        } catch (missing: FileNotFoundException) {
            if (file.baseFile.exists()) throw missing
            Libraries()
        }
    }
    val readError: Throwable? = initial.exceptionOrNull()

    @Volatile
    var data = initial.getOrDefault(Libraries())
        private set

    @Volatile
    var onChange: (() -> Unit)? = null

    fun editBookmarks(edit: (Bookmarks) -> Bookmarks) = edit { it.copy(bookmarks = edit(it.bookmarks)) }

    fun editScripts(edit: (UserScripts) -> UserScripts) = edit { it.copy(scripts = edit(it.scripts)) }

    fun importAll(libraries: List<LibraryImport>, restoreSettings: Boolean) = edit { current ->
        libraries.fold(current) { state, value ->
            when (value) {
                is LibraryImport.SavedBookmarks -> state.copy(bookmarks = state.bookmarks.merge(value.data))
                is LibraryImport.SavedScripts -> state.copy(scripts =
                    state.scripts.merge(value.data, restoreSettings, site.cleanupId))
                is LibraryImport.SingleScript -> state.copy(scripts = state.scripts.save(value.script, site.cleanupId))
            }
        }
    }

    @Synchronized
    private fun edit(transform: (Libraries) -> Libraries) {
        check(readError == null) { "应用内数据无法读取，已保留原文件" }
        val next = transform(data)
        if (next == data) return
        val bytes = format.encodeState(next).toByteArray(Charsets.UTF_8)
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            stream.fd.sync()
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
        file.finishWrite(stream)
        check(file.readFully().contentEquals(bytes)) { "应用内数据保存失败" }
        data = next
        onChange?.invoke()
    }
}
