package com.aken.xiachufang.webview.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.view.View
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ProgressBar
import com.aken.xiachufang.webview.RecipeApplication
import com.aken.xiachufang.webview.backup.LibraryImport
import com.aken.xiachufang.webview.backup.LibraryKind
import com.aken.xiachufang.webview.backup.Libraries
import com.aken.xiachufang.webview.backup.SharedBackups
import com.aken.xiachufang.webview.userscripts.ScriptFiles
import com.aken.xiachufang.webview.userscripts.ScriptRuntime
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executor

@Suppress("DEPRECATION")
class TransferScreens(
    private val activity: MainActivity,
    private val app: RecipeApplication,
    private val runtime: ScriptRuntime,
    state: Bundle?,
    private val changed: () -> Unit
) {
    private var kind = state?.getString("transferKind")?.let(LibraryKind::valueOf)
    private var exportScript = state?.getString("exportScript")

    fun save(state: Bundle) {
        state.putString("transferKind", kind?.name)
        state.putString("exportScript", exportScript)
    }

    fun chooseImport(kind: LibraryKind) {
        activity.showAppChoices("导入${kind.label}", listOf(
            AppMenuItem("从本地文件导入") {
                this.kind = kind
                launch(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*"), OPEN_FILE)
            },
            AppMenuItem("从 URL 直链下载") {
                activity.prompt("从 URL 导入${kind.label}", label = "下载直链") { url ->
                    work("正在下载…", app.transfers, {
                        app.files.decode(app.files.download(url), kind)
                    }, ::preview)
                }
            }
        ))
    }

    fun chooseExport(kind: LibraryKind, scriptId: String? = null) {
        this.kind = kind
        exportScript = scriptId
        val name = if (scriptId == null) "${kind.filename}.json" else {
            val script = app.store.data.scripts.entries.find { it.id == scriptId } ?: return
            script.name.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").take(100) + ".user.js"
        }
        val type = if (scriptId == null) "application/json" else "application/javascript"
        launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(type).putExtra(Intent.EXTRA_TITLE, name), SAVE_FILE)
    }

    fun chooseFolder() {
        launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
            SharedBackups.PERMISSIONS or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        ), SELECT_TREE)
    }

    fun description(): String = if (app.backups.tree == null) "尚未选择共享目录" else {
        LibraryKind.entries.joinToString("\n") { item ->
            val state = app.backups.status(item)
            val time = if (state.lastSuccess == 0L) "尚无成功记录"
                else DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(state.lastSuccess))
            "${item.label} · $time" + (state.error?.let { "\n备份失败 · $it" } ?: "")
        }
    }

    fun statusView() = activity.copy(description(), 14f).apply {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> text = description() }
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                app.backups.observe(listener)
                text = description()
            }
            override fun onViewDetachedFromWindow(view: View) {
                app.backups.forget(listener)
            }
        })
    }

    fun retryBackup() {
        app.backups.schedule()
        work("正在检查备份状态…", app.worker, { LibraryKind.entries.map(app.backups::status) }) {
            changed()
            val failures = it.mapNotNull(SharedBackups.BackupStatus::error)
            activity.notice(if (failures.isEmpty()) "备份已写入或已是最新" else "备份失败 · ${failures.first()}")
        }
    }

    fun result(code: Int, result: Int, intent: Intent?): Boolean {
        if (code !in setOf(OPEN_FILE, SAVE_FILE, SELECT_TREE)) return false
        val uri = intent?.data
        if (result != Activity.RESULT_OK || uri == null) return true
        when (code) {
            OPEN_FILE -> kind?.let { target ->
                work("正在读取文件…", app.transfers, {
                    app.files.decode(app.files.load(uri), target)
                }, ::preview)
            }
            SAVE_FILE -> kind?.let { target ->
                val id = exportScript
                val snapshot = app.store.data
                work("正在导出…", app.transfers, {
                    val body = if (id == null) app.store.format.export(snapshot, target)
                        else ScriptFiles.export(snapshot.scripts.entries.find { it.id == id } ?: error("脚本已删除"))
                    app.files.write(uri, body)
                }) { activity.notice("导出成功") }
            }
            SELECT_TREE -> {
                val flags = intent.flags and SharedBackups.PERMISSIONS
                work("正在检查备份目录…", app.worker, {
                    check(flags == SharedBackups.PERMISSIONS) { "请选择可读写的共享目录" }
                    activity.contentResolver.takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                    try {
                        app.backups.inspect(uri)
                    } catch (error: Exception) {
                        app.backups.releaseUnused(uri)
                        throw error
                    }
                }, ::confirmFolder)
            }
        }
        return true
    }

    private fun preview(import: LibraryImport) {
        if (import is LibraryImport.SingleScript) {
            val script = import.script
            val issues = runtime.issues(script)
            val message = buildString {
                append(script.name)
                append("\n版本 · ${script.version ?: "未填写"}")
                append("\n兼容情况 · ${issues.joinToString("、").ifEmpty { "支持当前脚本声明" }}")
                append("\n导入后默认关闭，可在脚本管理中查看和启用。")
            }
            activity.appDialog("导入脚本", activity.copy(message, 15f), positive = "导入") {
                applyImport(import)
                true
            }
        } else {
            val summary = when (import) {
                is LibraryImport.SavedBookmarks -> "${import.data.recipes.size} 条菜谱，${import.data.folders.size} 个文件夹"
                is LibraryImport.SavedScripts -> "${import.data.entries.size} 条脚本及其设置"
                is LibraryImport.SingleScript -> error("单脚本已显示预览")
            }
            activity.appDialog("确认合并", activity.copy(summary, 15f), positive = "合并") {
                applyImport(import)
                true
            }
        }
    }

    private fun applyImport(import: LibraryImport) {
        work("正在导入…", app.worker, {
            val fresh = app.store.data.scripts == Libraries().scripts
            app.store.importAll(listOf(import), restoreSettings = fresh)
        }) {
            changed()
            activity.notice("导入成功")
        }
    }

    private fun confirmFolder(recovery: SharedBackups.Recovery) {
        if (recovery.libraries.isEmpty()) {
            enableFolder(recovery)
            return
        }
        val message = recovery.libraries.joinToString("\n") {
            when (it) {
                is LibraryImport.SavedBookmarks -> "收藏 · ${it.data.recipes.size} 条"
                is LibraryImport.SavedScripts -> "脚本 · ${it.data.entries.size} 条"
                is LibraryImport.SingleScript -> it.script.name
            }
        }
        activity.appDialog("发现旧备份", activity.copy(message, 15f), positive = "恢复并备份") {
            enableFolder(recovery)
            true
        }.setOnCancelListener { app.backups.releaseUnused(recovery.tree) }
    }

    private fun enableFolder(recovery: SharedBackups.Recovery) {
        work("正在配置自动备份…", app.worker, {
            try {
                app.backups.enable(recovery)
            } catch (error: Exception) {
                app.backups.releaseUnused(recovery.tree)
                throw error
            }
        }) {
            retryBackup()
        }
    }

    private fun launch(intent: Intent, request: Int) {
        try {
            activity.startActivityForResult(intent, request)
        } catch (_: ActivityNotFoundException) {
            activity.notice("设备没有可用的系统文件选择器")
        }
    }

    private fun <T> work(label: String, executor: Executor, operation: () -> T, done: (T) -> Unit) {
        val content = activity.column(0).apply {
            addView(ProgressBar(activity), LinearLayout.LayoutParams(activity.dp(40), activity.dp(40)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            })
        }
        val loading = activity.appDialog(label, content, positive = null, showCancel = false) { true }
        loading.setCancelable(false)
        executor.execute {
            val result = runCatching(operation)
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                loading.dismiss()
                result.onSuccess(done).onFailure {
                    val message = activity.copy(it.message ?: "请检查文件或网络后重试", 15f)
                    activity.appDialog("操作失败", message, positive = "关闭", showCancel = false) { true }
                }
            }
        }
    }

    private companion object {
        const val OPEN_FILE = 101
        const val SAVE_FILE = 102
        const val SELECT_TREE = 103
    }
}
