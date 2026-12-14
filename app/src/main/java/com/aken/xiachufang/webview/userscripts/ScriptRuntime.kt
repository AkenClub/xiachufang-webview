package com.aken.xiachufang.webview.userscripts

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.ConsoleMessage
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.aken.xiachufang.webview.backup.LibraryFormat
import com.aken.xiachufang.webview.backup.LibraryStore
import com.aken.xiachufang.webview.sites.SiteProfile
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.Executor

class ScriptRuntime(
    context: Context,
    private val site: SiteProfile,
    private val store: LibraryStore,
    private val worker: Executor
) {
    val supportsStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
    val supportsStorage = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
    val builtin = UserScript(id = site.cleanupId, name = "下厨房页面清理", version = site.cleanupVersion,
        code = context.assets.open(site.cleanupAsset).bufferedReader().use { it.readText() })
    private val runtime = context.assets.open("userscripts/runtime.js").bufferedReader().use { it.readText() }
    private val main = Handler(Looper.getMainLooper())
    private val tokens = hashMapOf<String, String>()
    private val registered = mutableListOf<ScriptHandler>()
    private val errors = hashMapOf<String, String>()
    private val sources = hashMapOf<String, String>()
    private var attached: WebView? = null
    private var registeredScripts: UserScripts? = null
    private var lateScripts = emptyList<String>()

    fun issues(script: UserScript): List<String> = runCatching {
        ScriptMetadata.parse(script.code).incompatibilities(supportsStart, supportsStorage)
    }.getOrElse { listOf(it.message ?: "脚本元数据无效") }

    fun lastError(id: String) = errors[id]

    fun attach(view: WebView) {
        attached = view
        registeredScripts = null
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) WebViewCompat.addWebMessageListener(view, "XcfScriptStorage", site.origins) {
            _, message, origin, mainFrame, reply ->
            if (!mainFrame || origin.toString() !in site.origins) return@addWebMessageListener
            if (message.type != WebMessageCompat.TYPE_STRING) return@addWebMessageListener
            val text = message.data?.takeIf { it.length <= 512 * 1024 } ?: return@addWebMessageListener
            val request = runCatching { JSONObject(text) }.getOrNull() ?: return@addWebMessageListener
            val token = request.optString("token")
            val id = tokens.entries.firstOrNull { it.value == token }?.key ?: return@addWebMessageListener
            val url = request.optString("url")
            if (!site.allowsScript(url) || !url.startsWith(origin.toString() + "/")) return@addWebMessageListener
            val operation = request.optString("operation")
            val grants = registeredScripts?.entries?.find { it.id == id }?.let {
                ScriptMetadata.parse(it.code).grants
            }.orEmpty()
            val allowed = when (operation) {
                "set" -> "GM_setValue" in grants || "GM.setValue" in grants
                "delete" -> "GM_deleteValue" in grants || "GM.deleteValue" in grants
                else -> false
            }
            if (!allowed) return@addWebMessageListener
            worker.execute {
                val result = runCatching {
                    val key = request.getString("key")
                    val value = if (operation == "set") LibraryFormat.jsonValue(request.get("value")) else null
                    store.editScripts {
                        check(it.entries.any { script -> script.id == id }) { "脚本已删除" }
                        it.setValue(id, key, value)
                    }
                }
                main.post {
                    if (attached !== view) return@post
                    result.exceptionOrNull()?.let { errors[id] = it.message ?: "脚本数据保存失败" }
                    sync()
                    val response = JSONObject().put("token", token).put("sequence", request.optInt("sequence"))
                        .put("ok", result.isSuccess).put("message", result.exceptionOrNull()?.message)
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                        reply.postMessage(response.toString())
                    }
                }
            }
        }
        sync()
    }

    fun detach(view: WebView) {
        if (attached !== view) return
        registered.forEach(ScriptHandler::remove)
        registered.clear()
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.removeWebMessageListener(view, "XcfScriptStorage")
        }
        attached = null
    }

    fun sync() {
        val view = attached ?: return
        val scripts = store.data.scripts
        if (registeredScripts == scripts) return
        registeredScripts = scripts
        registered.forEach(ScriptHandler::remove)
        registered.clear()
        val jobs = buildList {
            if (scripts.enabled) {
                if (scripts.builtinEnabled) add(compose(builtin,
                    ScriptMetadata(mapOf("run-at" to listOf(if (supportsStart) "document-start" else "document-end"),
                        "grant" to listOf("GM_addStyle")))))
                scripts.entries.filter(UserScript::enabled).forEach { script ->
                    if (issues(script).isEmpty()) add(compose(script, ScriptMetadata.parse(script.code)))
                }
            }
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            jobs.forEach { registered.add(WebViewCompat.addDocumentStartJavaScript(view, it, site.origins)) }
        } else {
            lateScripts = jobs
        }
    }

    fun pageFinished(view: WebView, url: String) {
        if (!supportsStart && view.url == url && site.allowsPage(url)) {
            lateScripts.forEach { view.evaluateJavascript(it, null) }
        }
    }

    fun console(message: ConsoleMessage): Boolean {
        if (message.messageLevel() != ConsoleMessage.MessageLevel.ERROR) return false
        val line = message.message()
        val marker = line.takeIf { it.startsWith("xcf-script:") }?.substringAfter(':')?.substringBefore(' ')
            ?: message.sourceId().substringAfterLast('/').removeSuffix(".js")
        val id = sources[marker] ?: return false
        errors[id] = line.removePrefix("xcf-script:$marker ").take(500)
        return true
    }

    private fun compose(script: UserScript, metadata: ScriptMetadata): String {
        val grants = metadata.grants
        val token = if (grants.any { it in ScriptMetadata.STORAGE_GRANTS }) {
            tokens.getOrPut(script.id) { UUID.randomUUID().toString() }
        } else null
        val marker = UUID.nameUUIDFromBytes(script.id.toByteArray(Charsets.UTF_8)).toString()
        sources[marker] = script.id
        fun directive(name: String) = JSONArray(metadata.directives[name].orEmpty())
        val config = JSONObject()
            .put("id", script.id).put("marker", marker).put("token", token)
            .put("origins", JSONArray(site.origins.toList()))
            .put("path", if (script.id == site.cleanupId) site.cleanupPath else site.scriptPath)
            .put("runAt", metadata.runAt.directive).put("grants", JSONArray(grants.toList()))
            .put("matches", directive("match")).put("includes", directive("include"))
            .put("excludes", directive("exclude")).put("excludeMatches", directive("exclude-match"))
            .put("values", JSONObject().apply {
                if (token != null) script.values.forEach { (key, value) -> put(key, LibraryFormat.parseValue(value)) }
            })
        val settings = config.toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
        return """
            (() => {
            $runtime
            xcfRun($settings, function(GM_addStyle, GM_getValue, GM_setValue, GM_deleteValue, GM_listValues, GM) {
            ${script.code}
            });
            })();
            //# sourceURL=xcf-scripts/$marker.js
        """.trimIndent()
    }
}
