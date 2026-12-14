package com.aken.xiachufang.webview.backup

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.aken.xiachufang.webview.userscripts.ScriptFiles
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.nio.ByteBuffer

data class ImportFile(val text: String, val name: String)

class LibraryFiles(private val resolver: ContentResolver, private val format: LibraryFormat) {
    fun load(uri: Uri): ImportFile {
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        val input = resolver.openInputStream(uri) ?: error("无法读取文件")
        return ImportFile(input.use(::readText), name.orEmpty())
    }

    fun download(value: String): ImportFile {
        var url = URI(value.trim())
        repeat(6) {
            val scheme = url.scheme?.lowercase()
            require(scheme in setOf("http", "https") && url.host != null && url.rawUserInfo == null) {
                "请输入有效的 HTTP 或 HTTPS 下载直链"
            }
            val connection = url.toURL().openConnection() as HttpURLConnection
            try {
                connection.apply {
                    instanceFollowRedirects = false
                    connectTimeout = 12_000
                    readTimeout = 12_000
                    setRequestProperty("Accept", "application/json, application/javascript, text/plain, */*")
                }
                val status = connection.responseCode
                if (status in setOf(301, 302, 303, 307, 308)) {
                    val next = url.resolve(connection.getHeaderField("Location") ?: error("下载重定向缺少地址"))
                    require(scheme != "https" || next.scheme.equals("https", true)) { "下载地址降级到非 HTTPS" }
                    url = next
                } else {
                    check(status in 200..299) { "下载失败，HTTP $status" }
                    check(!connection.contentType.orEmpty().contains("text/html", ignoreCase = true)) {
                        "下载地址返回了网页"
                    }
                    check(connection.contentLengthLong <= MAX_BYTES) { "导入文件超过 16 MB" }
                    val body = connection.inputStream.use(::readText)
                    return ImportFile(body, url.path.substringAfterLast('/'))
                }
            } finally {
                connection.disconnect()
            }
        }
        error("下载重定向次数过多")
    }

    fun decode(file: ImportFile, kind: LibraryKind): LibraryImport {
        if (kind == LibraryKind.BOOKMARKS) return format.read(file.text, kind).first
        val text = file.text.removePrefix("\uFEFF")
        val payload = if (text.trimStart().startsWith('{')) {
            runCatching { LibraryFormat.parseValue(text) as? JSONObject }.getOrNull()
        } else null
        if (file.name.endsWith(".json", true) || payload != null) return format.read(text, kind).first
        val name = file.name.replace(Regex("""(?i)(\.user)?\.js$"""), "")
        return LibraryImport.SingleScript(ScriptFiles.import(text, name))
    }

    fun write(uri: Uri, text: String) {
        val output = resolver.openOutputStream(uri, "wt") ?: error("无法打开目标文件")
        output.use { it.write(text.toByteArray(Charsets.UTF_8)) }
    }

    companion object {
        private const val MAX_BYTES = 16 * 1024 * 1024

        fun readText(input: InputStream): String {
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count == -1) break
                require(bytes.size() + count <= MAX_BYTES) { "导入文件超过 16 MB" }
                bytes.write(buffer, 0, count)
            }
            return Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
        }
    }
}
