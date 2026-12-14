package com.aken.xiachufang.webview.backup

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.security.MessageDigest
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

class SharedBackups(context: Context, private val store: LibraryStore, private val worker: Executor) {
    private val resolver = context.contentResolver
    private val prefs = context.getSharedPreferences("backups", Context.MODE_PRIVATE)
    private val queued = AtomicBoolean(false)
    private val files = LibraryFiles(resolver, store.format)

    val tree: Uri? get() = prefs.getString("tree", null)?.let(Uri::parse)

    fun status(kind: LibraryKind) = BackupStatus(
        prefs.getLong("${kind.name}.time", 0),
        prefs.getString("${kind.name}.error", null)
    )

    data class BackupStatus(val lastSuccess: Long, val error: String?)
    data class Recovery(val tree: Uri, val libraries: List<LibraryImport>)
    private data class Existing(val slot: Int, val library: LibraryImport, val sequence: Long)

    fun inspect(uri: Uri): Recovery {
        val docs = documents(uri)
        return Recovery(uri, LibraryKind.entries.mapNotNull { newest(it, docs)?.library })
    }

    fun observe(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun forget(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    fun enable(recovery: Recovery) {
        check(store.readError == null) { "应用内数据无法读取" }
        val refreshed = inspect(recovery.tree)
        check(refreshed == recovery) { "目录备份已变更，请重新选择目录" }
        val previous = tree
        if (refreshed.libraries.isNotEmpty()) {
            val fresh = store.data == Libraries()
            store.importAll(refreshed.libraries, restoreSettings = fresh)
        }
        val editor = prefs.edit().putString("tree", recovery.tree.toString())
        if (previous != recovery.tree) {
            LibraryKind.entries.forEach { kind ->
                editor.remove("${kind.name}.hash").remove("${kind.name}.time").remove("${kind.name}.error")
            }
        }
        check(editor.commit()) { "无法保存备份目录设置" }
        if (previous != recovery.tree) previous?.let(::release)
        schedule()
    }

    fun releaseUnused(uri: Uri) {
        if (uri != tree) release(uri)
    }

    fun schedule() {
        if (tree == null || store.readError != null || !queued.compareAndSet(false, true)) return
        worker.execute {
            queued.set(false)
            val directory = tree ?: return@execute
            val snapshot = store.data
            LibraryKind.entries.forEach { kind ->
                try {
                    save(directory, snapshot, kind)
                } catch (problem: Exception) {
                    prefs.edit().putString("${kind.name}.error", problem.message ?: "无法写入备份").apply()
                }
            }
        }
    }

    private fun save(directory: Uri, snapshot: Libraries, kind: LibraryKind) {
        val current = store.format.export(snapshot, kind)
        val hash = MessageDigest.getInstance("SHA-256").digest(current.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val docs = documents(directory)
        val previous = newest(kind, docs)
        if (previous != null && hash == prefs.getString("${kind.name}.hash", null) &&
            previous == newestMatching(kind, current, previous)) {
            prefs.edit().remove("${kind.name}.error").apply()
            return
        }
        val sequence = (previous?.sequence ?: 0) + 1
        val slot = if (previous?.slot == 0) 1 else 0
        val name = slotName(kind, slot)
        val uri = docs[name] ?: DocumentsContract.createDocument(
            resolver, root(directory), "application/json", name
        ) ?: error("无法创建备份文件")
        val body = store.format.export(snapshot, kind, sequence)
        files.write(uri, body)
        check(files.load(uri).text == body) { "备份文件写入不完整" }
        prefs.edit().putString("${kind.name}.hash", hash)
            .putLong("${kind.name}.time", System.currentTimeMillis())
            .remove("${kind.name}.error").apply()
    }

    private fun newestMatching(kind: LibraryKind, current: String, previous: Existing?): Existing? {
        if (previous == null) return null
        return previous.takeIf { previous.library == store.format.read(current, kind).first }
    }

    private fun newest(kind: LibraryKind, docs: Map<String, Uri>): Existing? {
        val named = (0..1).mapNotNull { slot -> docs[slotName(kind, slot)]?.let { slot to it } }
        val valid = named.mapNotNull { (slot, uri) ->
            runCatching {
                val (data, sequence) = store.format.read(files.load(uri).text, kind)
                Existing(slot, data, sequence)
            }.getOrNull()
        }
        check(named.isEmpty() || valid.isNotEmpty()) { "${kind.label}备份无法读取，已保留目录内的文件" }
        return valid.maxByOrNull(Existing::sequence)
    }

    private fun documents(tree: Uri): Map<String, Uri> {
        val id = DocumentsContract.getTreeDocumentId(tree)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME)
        val cursor = resolver.query(children, columns, null, null, null) ?: error("无法读取备份目录")
        return cursor.use {
            buildMap {
                while (it.moveToNext()) {
                    val name = it.getString(1)
                    if (LibraryKind.entries.any { kind -> name == slotName(kind, 0) || name == slotName(kind, 1) }) {
                        check(!containsKey(name)) { "备份目录有同名文件" }
                        put(name, DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0)))
                    }
                }
            }
        }
    }

    private fun root(tree: Uri) = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    private fun slotName(kind: LibraryKind, slot: Int) = "${kind.filename}.$slot.json"

    private fun release(uri: Uri) {
        runCatching { resolver.releasePersistableUriPermission(uri, PERMISSIONS) }
    }

    companion object {
        const val PERMISSIONS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
