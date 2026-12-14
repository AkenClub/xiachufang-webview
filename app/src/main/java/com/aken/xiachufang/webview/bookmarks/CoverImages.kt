package com.aken.xiachufang.webview.bookmarks

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import android.util.LruCache
import com.aken.xiachufang.webview.sites.SiteProfile
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.Executors

internal class CoverImages(context: Context, private val site: SiteProfile) {
    private val directory = File(context.cacheDir, "recipe-covers")
    private val worker = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())
    private val pending = mutableMapOf<String, MutableList<(Bitmap) -> Unit>>()
    private val memory = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    fun load(source: String?, show: (Bitmap) -> Unit = {}) {
        val url = site.coverUrl(source) ?: return
        memory.get(url)?.let { show(it); return }
        pending[url]?.let { it.add(show); return }
        pending[url] = mutableListOf(show)
        worker.execute {
            val image = runCatching { read(url) }.getOrNull()
            main.post {
                val callbacks = pending.remove(url).orEmpty()
                if (image != null) {
                    memory.put(url, image)
                    callbacks.forEach { it(image) }
                }
            }
        }
    }

    private fun read(url: String): Bitmap? {
        val key = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val file = File(directory, "$key.jpg")
        if (file.isFile) {
            BitmapFactory.decodeFile(file.path)?.let {
                file.setLastModified(System.currentTimeMillis())
                return it
            }
        }
        val bytes = download(url) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val size = maxOf(bounds.outWidth, bounds.outHeight)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || size > 24_000) return null
        var sample = 1
        while (size / sample > 720) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        runCatching { cache(file, bitmap) }
        return bitmap
    }

    private fun download(url: String): ByteArray? {
        var target = url
        repeat(3) {
            val connection = URI(target).toURL().openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 5000
                connection.readTimeout = 6000
                connection.setRequestProperty("Accept", "image/*")
                val status = connection.responseCode
                if (status in 300..399) {
                    val next = connection.getHeaderField("Location") ?: return null
                    target = site.coverUrl(URI(target).resolve(next).toString()) ?: return null
                } else {
                    if (status != 200 || connection.contentType?.startsWith("image/") != true ||
                        connection.contentLength > MAX_DOWNLOAD) return null
                    return connection.inputStream.use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (output.size() + count > MAX_DOWNLOAD) return null
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    }
                }
            } finally {
                connection.disconnect()
            }
        }
        return null
    }

    private fun cache(file: File, image: Bitmap) = synchronized(directory) {
        directory.mkdirs()
        val atomic = AtomicFile(file)
        val output = atomic.startWrite()
        try {
            check(image.compress(Bitmap.CompressFormat.JPEG, 87, output))
            atomic.finishWrite(output)
        } catch (error: Exception) {
            atomic.failWrite(output)
            throw error
        }
        val entries = directory.listFiles().orEmpty()
        var size = entries.sumOf { it.length() }
        for (entry in entries.sortedBy { it.lastModified() }) {
            if (size <= MAX_DISK) break
            val length = entry.length()
            if (entry.delete()) size -= length
        }
    }

    private companion object {
        const val MAX_DOWNLOAD = 6 * 1024 * 1024
        const val MAX_DISK = 24 * 1024 * 1024L
    }
}
