package com.aken.xiachufang.webview.webview

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Message
import android.view.View
import android.webkit.CookieManager
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewRenderProcess
import android.webkit.WebViewRenderProcessClient
import android.widget.FrameLayout
import com.aken.xiachufang.webview.sites.RecipePage
import com.aken.xiachufang.webview.sites.SiteProfile
import com.aken.xiachufang.webview.userscripts.ScriptRuntime
import org.json.JSONObject
import java.util.UUID

data class RecipeDetails(val title: String?, val coverUrl: String?)

class RecipeBrowser(
    private val container: FrameLayout,
    private val site: SiteProfile,
    private val scripts: ScriptRuntime,
    private val onPage: (url: String?, title: String?) -> Unit,
    private val onProgress: (Int) -> Unit,
    private val onError: (String?) -> Unit,
    private val onNotice: (String) -> Unit,
    private val isBookmarked: (RecipePage) -> Boolean,
    private val onBookmarkToggle: (RecipePage) -> Unit,
    private val onHeaderColor: (Int?) -> Unit,
    private val onRecipeCover: (RecipePage, String) -> Unit
) {
    private val context: Context get() = container.context
    private var lastAllowed: String? = null
    private var currentTarget: String? = null
    private var failedUrl: String? = null
    private var recipeTitle: String? = null
    private var titleEpoch = 0
    private var bookmarkAction: String? = null
    private var pageBottomInset = 0
    private val pageChrome = context.assets.open("sites/xiachufang/page-chrome.js").bufferedReader().use { it.readText() }
    private val recipeDetails = context.assets.open("sites/xiachufang/recipe-details.js").bufferedReader().use { it.readText() }
    private var restoredAfterRejection = false
    private val popups = mutableSetOf<WebView>()
    private var unresponsive = false
    private var restartRenderer = false
    private var webView = createView()

    fun start(state: Bundle?) {
        val history = state?.let(webView::restoreState)
        if (history?.currentItem?.url?.let(site::allowsPage) == true) {
            lastAllowed = history.currentItem?.url
            currentTarget = lastAllowed
            publish(webView)
            updatePageChrome()
            return
        }
        open(site.home)
    }

    fun save(state: Bundle) {
        webView.saveState(state)
    }

    fun open(url: String) {
        if (!site.allowsPage(url)) {
            onNotice("此链接无法在应用内打开")
            return
        }
        scripts.sync()
        restoredAfterRejection = false
        begin(url)
        webView.loadUrl(url)
    }

    fun refresh() {
        scripts.sync()
        restoredAfterRejection = false
        if (unresponsive && android.os.Build.VERSION.SDK_INT >= 29) {
            restartRenderer = true
            if (webView.webViewRenderProcess?.terminate() == true) return
            restartRenderer = false
        }
        failedUrl?.let { open(it); return }
        val url = webView.url?.takeIf(site::allowsPage) ?: site.home
        begin(url)
        if (webView.url == url) webView.reload() else webView.loadUrl(url)
    }

    fun back(): Boolean {
        val history = webView.copyBackForwardList()
        for (index in history.currentIndex - 1 downTo 0) {
            val url = history.getItemAtIndex(index)?.url ?: continue
            if (site.allowsPage(url)) {
                scripts.sync()
                begin(url)
                webView.goBackOrForward(index - history.currentIndex)
                return true
            }
        }
        return false
    }

    fun scrollToTop() {
        webView.scrollTo(webView.scrollX, 0)
    }

    fun destroy() {
        popups.toList().forEach(::closePopup)
        dispose(webView)
    }

    private fun begin(url: String) {
        failedUrl = null
        currentTarget = url
        recipeTitle = null
        titleEpoch++
        bookmarkAction = null
        onHeaderColor(null)
        onError(null)
        onProgress(0)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createView(): WebView = WebView(context).also { view ->
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(true)
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, false)
        view.webViewClient = client()
        view.webChromeClient = chrome()
        view.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) view.post {
                if (view === webView) updatePageChrome()
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            view.webViewRenderProcessClient = object : WebViewRenderProcessClient() {
                override fun onRenderProcessUnresponsive(view: WebView, renderer: WebViewRenderProcess?) {
                    if (!unresponsive) onNotice("网页无响应。可在设置里停用脚本，再刷新恢复。")
                    unresponsive = true
                }

                override fun onRenderProcessResponsive(view: WebView, renderer: WebViewRenderProcess?) {
                    unresponsive = false
                }
            }
        }
        scripts.attach(view)
        container.addView(view, 0, FrameLayout.LayoutParams(-1, -1))
    }

    private fun client() = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            if (request.url.scheme == "xcf-webview") {
                if (view === webView && failedUrl == null && request.isForMainFrame &&
                    request.hasGesture() && !request.isRedirect && url == bookmarkAction) {
                    view.url?.let(site::recipe)?.let(onBookmarkToggle)
                }
                return true
            }
            if (site.isAppLink(url)) return true
            if (!request.isForMainFrame) return !site.isBrowserLink(url)
            if (site.allowsPage(url)) return false
            if (request.hasGesture() && !request.isRedirect && site.isBrowserLink(url)) {
                openExternal(url)
            }
            return true
        }

        override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
            if (!site.allowsPage(url)) {
                returnToAllowed(view)
                return
            }
            begin(url)
            view.visibility = View.INVISIBLE
            onPage(null, null)
        }

        override fun onPageCommitVisible(view: WebView, url: String) {
            if (!site.allowsPage(url)) {
                returnToAllowed(view)
                return
            }
            if (failedUrl == null) {
                lastAllowed = url
                restoredAfterRejection = false
                view.visibility = View.VISIBLE
                publish(view)
                updatePageChrome()
                updateRecipeTitle(view, url)
            }
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (site.allowsPage(url) && failedUrl == null && view.url == url) {
                scripts.pageFinished(view, url)
                lastAllowed = url
                view.visibility = View.VISIBLE
                publish(view)
                updatePageChrome()
                updateRecipeTitle(view, url)
            }
            if (view.url == url) onProgress(100)
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            if (site.allowsPage(url)) publish(view)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) fail(view, request.url.toString(), "无法连接到网页")
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            if (request.isForMainFrame && response.statusCode != 403 && response.statusCode != 429) {
                fail(view, request.url.toString(), "网页返回 HTTP ${response.statusCode}")
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            val url = currentTarget ?: lastAllowed ?: site.home
            val resume = restartRenderer
            restartRenderer = false
            unresponsive = false
            dispose(view)
            webView = createView()
            if (resume) open(url) else fail(webView, url, "网页已停止运行")
            return true
        }
    }

    private fun chrome() = object : WebChromeClient() {
        override fun onConsoleMessage(message: ConsoleMessage): Boolean = scripts.console(message)

        override fun onProgressChanged(view: WebView, newProgress: Int) {
            if (view === webView && failedUrl == null) onProgress(newProgress)
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            if (view.visibility == View.VISIBLE) publish(view)
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (!isUserGesture) return false
            val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
            val popup = WebView(context)
            popup.settings.blockNetworkLoads = true
            popup.settings.allowFileAccess = false
            popup.settings.allowContentAccess = false
            popup.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(window: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame) return true
                    val url = request.url.toString()
                    if (!site.isAppLink(url) && !request.isRedirect) {
                        if (site.allowsPage(url)) open(url)
                        else if (site.isBrowserLink(url)) openExternal(url)
                    }
                    container.post { closePopup(window) }
                    return true
                }

                override fun onRenderProcessGone(window: WebView, detail: RenderProcessGoneDetail): Boolean {
                    closePopup(window)
                    return true
                }
            }
            popups.add(popup)
            transport.webView = popup
            resultMsg.sendToTarget()
            container.postDelayed({ closePopup(popup) }, 5_000)
            return true
        }
    }

    private fun closePopup(popup: WebView) {
        if (popups.remove(popup)) popup.destroy()
    }

    private fun dispose(view: WebView) {
        scripts.detach(view)
        container.removeView(view)
        view.destroy()
    }

    private fun publish(view: WebView) {
        val url = view.url?.takeIf(site::allowsPage)?.takeIf { failedUrl == null }
        onPage(url, recipeTitle ?: view.title)
    }

    fun setPageBottomInset(pixels: Int) {
        if (pageBottomInset == pixels) return
        pageBottomInset = pixels
        updatePageChrome()
    }

    fun updatePageChrome() {
        val view = webView
        val url = view.url?.takeIf(site::allowsCleanup) ?: return
        if (failedUrl != null || view.visibility != View.VISIBLE) return
        val recipe = site.recipe(url)
        if (recipe != null && bookmarkAction == null) {
            bookmarkAction = "xcf-webview://bookmark/${UUID.randomUUID()}"
        }
        val arguments = JSONObject()
            .put("url", url)
            .put("action", if (recipe == null) JSONObject.NULL else bookmarkAction)
            .put("saved", recipe?.let(isBookmarked) ?: false)
            .put("bottomInset", pageBottomInset)
            .put("viewWidth", view.width)
        val epoch = titleEpoch
        view.evaluateJavascript("$pageChrome($arguments)") { result ->
            if (view !== webView || titleEpoch != epoch || view.url != url || failedUrl != null) return@evaluateJavascript
            onHeaderColor(result?.toIntOrNull()?.takeIf { it in 0..0xffffff }?.let { Color.BLACK or it })
        }
    }

    private fun updateRecipeTitle(view: WebView, url: String) {
        val recipe = site.recipe(url) ?: return
        captureDetails(view, url) { details ->
            if (details == null) return@captureDetails
            recipeTitle = details.title ?: recipeTitle
            publish(view)
            details.coverUrl?.let { onRecipeCover(recipe, it) }
        }
    }

    fun readRecipeDetails(recipe: RecipePage, result: (RecipeDetails?) -> Unit) {
        val view = webView
        val url = view.url
        if (url == null || site.recipe(url)?.id != recipe.id || failedUrl != null) {
            result(null)
            return
        }
        captureDetails(view, url, result)
    }

    private fun captureDetails(view: WebView, url: String, done: (RecipeDetails?) -> Unit) {
        val epoch = titleEpoch
        view.evaluateJavascript("$recipeDetails(${JSONObject.quote(url)})") { result ->
            if (view !== webView || titleEpoch != epoch || view.url != url || failedUrl != null) {
                done(null)
                return@evaluateJavascript
            }
            val data = result?.let { runCatching { JSONObject(it) }.getOrNull() }
            val covers = data?.optJSONArray("covers")
            val cover = covers?.let { list ->
                (0 until minOf(list.length(), 12)).asSequence()
                    .mapNotNull { site.coverUrl(list.optString(it)) }.firstOrNull()
            }
            val title = (data?.opt("title") as? String)?.trim()?.take(240)?.takeIf { it.isNotEmpty() }
            done(RecipeDetails(title, cover))
        }
    }

    private fun fail(view: WebView, url: String, message: String) {
        if (!site.allowsPage(url) || (url != currentTarget && url != view.url)) return
        failedUrl = url
        bookmarkAction = null
        onHeaderColor(null)
        view.visibility = View.INVISIBLE
        onError(message)
        onProgress(100)
        onPage(null, null)
    }

    private fun returnToAllowed(view: WebView) {
        view.visibility = View.INVISIBLE
        view.stopLoading()
        val expected = currentTarget ?: site.home
        view.post {
            if (view !== webView || expected != currentTarget) return@post
            if (!restoredAfterRejection && lastAllowed != null) {
                restoredAfterRejection = true
                if (!back()) view.loadUrl(checkNotNull(lastAllowed))
                return@post
            }
            fail(view, expected, "已拦截站外跳转")
        }
    }

    private fun openExternal(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: ActivityNotFoundException) {
            onNotice("没有可用的浏览器")
        }
    }
}
