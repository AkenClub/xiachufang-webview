package com.aken.xiachufang.webview.ui

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewConfiguration
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.aken.xiachufang.webview.R
import com.aken.xiachufang.webview.RecipeApplication
import com.aken.xiachufang.webview.sites.RecipePage
import com.aken.xiachufang.webview.userscripts.ScriptRuntime
import com.aken.xiachufang.webview.webview.RecipeBrowser

@Suppress("DEPRECATION")
class MainActivity : Activity() {
    private lateinit var browser: RecipeBrowser
    private lateinit var screens: LibraryScreens
    private lateinit var transfers: TransferScreens
    private lateinit var controls: BrowserControls
    private lateinit var overlays: FrameLayout
    private lateinit var browserSurface: LinearLayout
    private lateinit var progressTrack: FrameLayout
    private lateinit var runtime: ScriptRuntime
    private lateinit var app: RecipeApplication
    private var panel: Panel? = null
    private var renderedPanel: Panel? = null
    private var lastBrowseTap: Long? = null
    private val panelScroll = mutableMapOf<Panel, Int>()
    private var page: RecipePage? = null
    private var title: String? = null
    private var pageHeaderColor: Int? = null
    private var bookmarkRequest: Any? = null
    private var bookmarkDialog: Dialog? = null
    private val preferences by lazy { getSharedPreferences("app", MODE_PRIVATE) }

    enum class Panel { START, BOOKMARKS, SETTINGS, SCRIPTS, BACKUP, ABOUT }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as RecipeApplication
        runtime = ScriptRuntime(this, app.site, app.store, app.worker)
        val root = FrameLayout(this).apply {
            background = pastelBackdrop()
            clipChildren = false
            clipToPadding = false
        }
        browserSurface = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.surface))
        }
        root.addView(browserSurface, FrameLayout.LayoutParams(-1, -1))
        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            progressTintList = ColorStateList.valueOf(getColor(R.color.accent))
            progressBackgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
            visibility = View.INVISIBLE
        }
        progressTrack = FrameLayout(this).apply {
            setBackgroundColor(getColor(R.color.surface))
            addView(progress, FrameLayout.LayoutParams(-1, -1))
        }
        browserSurface.addView(progressTrack, LinearLayout.LayoutParams(-1, dp(3)))
        val pages = FrameLayout(this)
        browserSurface.addView(pages, LinearLayout.LayoutParams(-1, 0, 1f))

        val errorText = TextView(this).apply {
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.ink))
        }
        val errorPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            visibility = View.GONE
            setBackgroundColor(getColor(R.color.surface))
            addView(errorText)
            addView(primaryAction("重试") { browser.refresh() },
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(14) })
        }
        pages.addView(errorPanel, FrameLayout.LayoutParams(-1, -1))
        overlays = FrameLayout(this).apply {
            visibility = View.GONE
            background = pastelBackdrop()
            isClickable = true
        }
        root.addView(overlays, FrameLayout.LayoutParams(-1, -1))
        controls = BrowserControls(
            this,
            onBrowse = ::browse,
            onLibrary = { show(Panel.BOOKMARKS) },
            onMore = ::showMenu
        )
        root.addView(controls.view, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            marginStart = dp(14)
            marginEnd = dp(14)
            bottomMargin = controls.bottomMargin
        })
        controls.view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateContentInsets() }
        setContentView(root)

        browser = RecipeBrowser(
            pages, app.site, runtime,
            onPage = { url, label ->
                if (url == null) lastBrowseTap = null
                val nextPage = url?.let(app.site::recipe)
                if (page?.id != nextPage?.id) {
                    bookmarkRequest = null
                    bookmarkDialog?.dismiss()
                }
                page = nextPage
                title = label
            },
            onProgress = {
                progress.progress = it
                progress.visibility = if (it >= 100) View.INVISIBLE else View.VISIBLE
            },
            onError = {
                errorText.text = it
                errorPanel.visibility = if (it == null) View.GONE else View.VISIBLE
            },
            onNotice = ::notice,
            isBookmarked = { recipe -> app.store.data.bookmarks.recipes.any { it.recipe.id == recipe.id } },
            onBookmarkToggle = ::toggleBookmark,
            onRecipeCover = ::fillBookmarkCover,
            onHeaderColor = { color ->
                pageHeaderColor = color
                updateStatusBar()
            }
        )
        transfers = TransferScreens(this, app, runtime, savedInstanceState, ::refreshPanel)
        screens = LibraryScreens(this, app, runtime, transfers, ::show, ::finishStart) {
            show(null)
            browser.open(it)
        }
        screens.restore(savedInstanceState)
        Panel.entries.forEach { destination ->
            panelScroll[destination] = savedInstanceState?.getInt("scroll.${destination.name}") ?: 0
        }
        val restoredPanel = savedInstanceState?.getString("panel")?.let(Panel::valueOf)
        show(restoredPanel ?: if (preferences.getBoolean("started", false)) null else Panel.START)
        browser.start(savedInstanceState?.getBundle("browser"))
        app.store.readError?.let { notice("应用内数据无法读取，原文件已保留") }
    }

    private fun browse() {
        val now = SystemClock.uptimeMillis()
        val previousTap = lastBrowseTap
        val doubleTap = previousTap != null && now - previousTap <= ViewConfiguration.getDoubleTapTimeout()
        if (panel != null) show(null)
        lastBrowseTap = if (doubleTap) null else now
        if (doubleTap) browser.scrollToTop()
    }

    private fun show(destination: Panel?) {
        lastBrowseTap = null
        val returningToPage = panel != null && destination == null
        if (panel == Panel.START && destination != Panel.START) {
            preferences.edit().putBoolean("started", true).apply()
        }
        panel = destination
        updateStatusBar()
        refreshPanel()
        if (returningToPage) browser.updatePageChrome()
    }

    private fun finishStart() {
        preferences.edit().putBoolean("started", true).apply()
        show(null)
    }

    private fun refreshPanel() {
        runtime.sync()
        rememberScroll()
        overlays.removeAllViews()
        overlays.visibility = if (panel == null) View.GONE else View.VISIBLE
        browserSurface.importantForAccessibility = if (panel == null) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        renderedPanel = panel
        panel?.let { destination ->
            val screen = screens.render(destination)
            overlays.addView(screen, FrameLayout.LayoutParams(-1, -1))
            screen.post { screen.scrollTo(0, panelScroll[destination] ?: 0) }
        }
        updateControls()
    }

    private fun rememberScroll() {
        renderedPanel?.let { destination ->
            overlays.getChildAt(0)?.let { panelScroll[destination] = it.scrollY }
        }
    }

    private fun updateControls() {
        controls.update(panel)
        updateContentInsets()
    }

    private fun updateStatusBar() {
        val webColor = pageHeaderColor ?: getColor(R.color.surface)
        progressTrack.setBackgroundColor(webColor)
        val color = if (panel == null) webColor else getColor(R.color.peach)
        window.statusBarColor = color
        val flags = window.decorView.systemUiVisibility
        val lightStatusBar = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        window.decorView.systemUiVisibility = if (Color.luminance(color) > 0.179f) {
            flags or lightStatusBar
        } else {
            flags and lightStatusBar.inv()
        }
    }

    private fun updateContentInsets() {
        val browserInset = controls.contentInset()
        if (::browser.isInitialized) browser.setPageBottomInset(browserInset)
        val panelInset = if (panel == Panel.START) 0 else browserInset
        overlays.getChildAt(0)?.let { screen ->
            if (screen.paddingBottom != panelInset) screen.setPadding(0, 0, 0, panelInset)
        }
    }

    private fun showMenu(anchor: View) {
        lastBrowseTap = null
        showAppMenu(anchor, listOf(
            AppMenuItem("下厨房首页") {
                show(null)
                browser.open(app.site.home)
            },
            AppMenuItem("刷新网页") {
                show(null)
                browser.refresh()
            },
            AppMenuItem("设置") { show(Panel.SETTINGS) }
        ))
    }

    private fun toggleBookmark(recipe: RecipePage) {
        if (panel != null || page?.id != recipe.id || bookmarkRequest != null || bookmarkDialog?.isShowing == true) return
        val existing = app.store.data.bookmarks.recipes.firstOrNull { it.recipe.id == recipe.id }
        if (existing != null) {
            removeWebBookmark(recipe)
            return
        }
        val request = Any()
        bookmarkRequest = request
        browser.readRecipeDetails(recipe) { details ->
            if (bookmarkRequest !== request) return@readRecipeDetails
            bookmarkRequest = null
            if (details == null || isFinishing || isDestroyed || panel != null || page?.id != recipe.id) return@readRecipeDetails
            val name = details.title ?: recipeTitle(recipe, title)
            val dialog = screens.chooseBookmarkFolder(name, details.coverUrl) { folder ->
                saveWebBookmark(recipe, name, details.coverUrl, folder)
            }
            bookmarkDialog = dialog
            dialog.setOnDismissListener { if (bookmarkDialog === dialog) bookmarkDialog = null }
        }
    }

    private fun saveWebBookmark(recipe: RecipePage, name: String, cover: String?, folderId: String?): Boolean {
        try {
            var added = false
            app.store.editBookmarks { data ->
                val folder = data.folders.firstOrNull { it.id == folderId }
                val next = data.add(recipe, name, name, folder?.id, cover)
                added = next !== data
                next
            }
            browser.updatePageChrome()
            if (added) app.covers.load(cover)
            return true
        } catch (error: Exception) {
            notice(error.message ?: "无法保存收藏")
            return false
        }
    }

    private fun removeWebBookmark(recipe: RecipePage) {
        try {
            app.store.editBookmarks { it.remove(recipe.id) }
            browser.updatePageChrome()
        } catch (error: Exception) {
            notice(error.message ?: "无法更新收藏")
        }
    }

    private fun fillBookmarkCover(recipe: RecipePage, cover: String) {
        if (app.store.data.bookmarks.recipes.none { it.recipe.id == recipe.id && it.coverUrl == null }) return
        app.worker.execute {
            runCatching { app.store.editBookmarks { it.fillCover(recipe.id, cover) } }
        }
    }

    override fun onBackPressed() {
        when (panel) {
            Panel.SCRIPTS, Panel.BACKUP, Panel.ABOUT -> show(Panel.SETTINGS)
            Panel.START -> finishStart()
            Panel.BOOKMARKS, Panel.SETTINGS -> show(null)
            null -> if (!browser.back()) super.onBackPressed()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (!transfers.result(requestCode, resultCode, data)) super.onActivityResult(requestCode, resultCode, data)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        val history = Bundle()
        browser.save(history)
        outState.putBundle("browser", history)
        outState.putString("panel", panel?.name)
        rememberScroll()
        panelScroll.forEach { (destination, scroll) -> outState.putInt("scroll.${destination.name}", scroll) }
        screens.save(outState)
        transfers.save(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        bookmarkRequest = null
        bookmarkDialog?.dismiss()
        browser.destroy()
        super.onDestroy()
    }

    fun notice(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    fun action(label: String, click: () -> Unit) = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
        text = label
        isAllCaps = false
        minWidth = dp(48)
        minimumWidth = dp(48)
        minHeight = dp(48)
        minimumHeight = dp(48)
        textSize = 14f
        setTextColor(getColor(R.color.accent_deep))
        backgroundTintList = null
        background = pressable()
        setPadding(dp(12), dp(4), dp(12), dp(4))
        buttonPressFeedback()
        setOnClickListener { click() }
    }
}
