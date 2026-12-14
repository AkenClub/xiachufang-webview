package com.aken.xiachufang.webview.ui

import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import com.aken.xiachufang.webview.R
import com.aken.xiachufang.webview.RecipeApplication
import com.aken.xiachufang.webview.backup.LibraryKind
import com.aken.xiachufang.webview.bookmarks.Bookmark
import com.aken.xiachufang.webview.bookmarks.Folder
import com.aken.xiachufang.webview.ui.MainActivity.Panel
import com.aken.xiachufang.webview.userscripts.ScriptMetadata
import com.aken.xiachufang.webview.userscripts.ScriptRuntime
import com.aken.xiachufang.webview.userscripts.ScriptSource
import com.aken.xiachufang.webview.userscripts.UserScript
import java.lang.ref.WeakReference
import java.util.UUID

class LibraryScreens(
    private val activity: MainActivity,
    private val app: RecipeApplication,
    private val runtime: ScriptRuntime,
    private val transfers: TransferScreens,
    private val show: (Panel?) -> Unit,
    private val finishStart: () -> Unit,
    private val open: (String) -> Unit
) {
    private val store get() = app.store
    private data class FolderSelection(val id: String?)
    private var folderSelection: FolderSelection? = null
    private var focusSelectedFolder = false

    fun restore(state: Bundle?) {
        if (state?.getBoolean("filterBookmarks") == true) {
            folderSelection = FolderSelection(state.getString("bookmarkFolder"))
        }
    }

    fun save(state: Bundle) {
        state.putBoolean("filterBookmarks", folderSelection != null)
        state.putString("bookmarkFolder", folderSelection?.id)
    }

    fun render(panel: Panel) = ScrollView(activity).apply {
        clipToPadding = false
        addView(activity.column().apply {
            when (panel) {
                Panel.START -> start()
                Panel.BOOKMARKS -> bookmarks()
                Panel.SETTINGS -> settings()
                Panel.SCRIPTS -> scripts()
                Panel.BACKUP -> backup()
                Panel.ABOUT -> about()
            }
        })
    }

    private fun bookmarkMenu(item: Bookmark, anchor: View) {
        activity.showAppMenu(anchor, listOf(
            AppMenuItem("编辑收藏") { editBookmark(item) },
            AppMenuItem("取消收藏", destructive = true) {
                confirm("取消收藏", "从收藏列表移除「${item.name}」？") {
                    change(Panel.BOOKMARKS) { store.editBookmarks { it.remove(item.recipe.id) } }
                }
            }
        ))
    }

    private fun LinearLayout.start() {
        heading("下厨房网页")
        hint("浏览菜谱，收藏到手机。")
        addView(activity.primaryAction("开始浏览", click = finishStart), LinearLayout.LayoutParams(-1, -2))
        group("迁移数据") {
            row("导入旧收藏") { transfers.chooseImport(LibraryKind.BOOKMARKS) }
            row("导入旧脚本") { transfers.chooseImport(LibraryKind.SCRIPTS) }
            row("选择自动备份目录", openRow = transfers::chooseFolder)
        }
    }

    private fun LinearLayout.settings() {
        heading("设置")
        val scripts = store.data.scripts
        group("网页") {
            toggle("启用用户脚本", "切换后刷新网页生效", scripts.enabled) { enabled ->
                change(Panel.SETTINGS) { store.editScripts { it.copy(enabled = enabled) } }
            }
            row("管理用户脚本", "内置清理与自定义脚本") { show(Panel.SCRIPTS) }
        }
        group("数据") {
            row("导入、导出与备份", "收藏库、脚本库与共享目录") { show(Panel.BACKUP) }
        }
        group("项目") {
            row("关于", "项目介绍、数据与许可") { show(Panel.ABOUT) }
        }
    }

    private fun LinearLayout.about() {
        settingsSubpageHeading("关于")
        group("项目介绍") {
            itemNote("个人开发的非官方下厨房网页浏览工具，与下厨房官方无关联。")
        }
        group("内容归属") {
            itemNote("网页内容由原网站提供，相关权利归原权利人所有。")
        }
        group("数据与隐私") {
            itemNote("收藏及脚本保存在本地。浏览网页时会直接访问相关网站，备份文件请妥善保管。")
        }
        group("开源许可") {
            itemNote("本项目原创代码采用 MIT License 开源。")
        }
    }

    private fun LinearLayout.backup() {
        settingsSubpageHeading("导入、导出与备份")
        hint("导出和备份文件均为明文，请妥善保管。")
        group("手动迁移") {
            row("导入收藏") { transfers.chooseImport(LibraryKind.BOOKMARKS) }
            row("导出收藏库") { transfers.chooseExport(LibraryKind.BOOKMARKS) }
            row("导入脚本") { transfers.chooseImport(LibraryKind.SCRIPTS) }
            row("导出脚本库") { transfers.chooseExport(LibraryKind.SCRIPTS) }
        }
        group("自动备份") {
            addView(transfers.statusView().apply {
                setPadding(activity.dp(13), activity.dp(12), activity.dp(13), activity.dp(8))
            })
            row(if (app.backups.tree == null) "选择共享目录" else "重新选择共享目录", openRow = transfers::chooseFolder)
            if (app.backups.tree != null) row("重试备份", openRow = transfers::retryBackup)
        }
    }

    private fun LinearLayout.bookmarks() {
        val library = store.data.bookmarks
        if (folderSelection?.id?.let { id -> library.folders.none { it.id == id } } == true) folderSelection = null
        val selected = folderSelection
        val currentFolder = library.folders.firstOrNull { it.id == selected?.id }
        val items = library.recipes.filter { selected == null || it.folderId == selected.id }
        addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(activity.column(0).apply {
                heading("收藏夹")
                hint("${items.size} 道已收藏菜谱")
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(activity.action("新建文件夹") {
                activity.prompt("新建文件夹", label = "文件夹名称") {
                    store.editBookmarks { data -> data.saveFolder(null, it) }
                    show(Panel.BOOKMARKS)
                }
            }.apply {
                setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_add, 0, 0, 0)
                compoundDrawablePadding = activity.dp(4)
                setPadding(activity.dp(8), activity.dp(4), activity.dp(8), activity.dp(4))
                maxWidth = activity.dp(132)
            })
        })
        addView(folderFilters(library.folders, currentFolder), LinearLayout.LayoutParams(-1, -2))
        if (items.isEmpty()) {
            group(null) { itemNote(if (library.recipes.isEmpty()) "点菜谱页右上角的「收藏」，就会出现在这里。"
                else "这个文件夹还没有收藏。")
            }
            return
        }
        val folderNames = library.folders.associate { it.id to it.name }
        val columns = if (activity.resources.configuration.screenWidthDp >= 600) 3 else 2
        val gap = activity.dp(12)
        items.chunked(columns).forEach { chunk ->
            addView(LinearLayout(activity).apply {
                repeat(columns) { index ->
                    val card = chunk.getOrNull(index)?.let { item ->
                        val folderName = item.folderId?.let(folderNames::get) ?: "未分组"
                        bookmarkCard(item, folderName)
                    } ?: View(activity)
                    addView(card, LinearLayout.LayoutParams(0, -2, 1f).apply {
                        if (index > 0) marginStart = gap
                    })
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = gap })
        }
    }

    private fun bookmarkCard(item: Bookmark, folderName: String) = activity.column(0).apply {
        clipToOutline = true
        background = activity.shape(R.color.surface, 18)
        foreground = activity.pressable(radius = 18)
        contentDescription = "打开${item.name}，$folderName"
        isFocusable = true
        buttonRole()
        setOnClickListener { open(item.recipe.url) }
        addView(cover(item.coverUrl), LinearLayout.LayoutParams(-1, activity.dp(116)))
        addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = activity.dp(61)
            setPadding(activity.dp(10), activity.dp(4), 0, activity.dp(4))
            addView(activity.column(0).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                addView(activity.copy(item.name, 15f, emphasized = true).apply {
                    setLines(2)
                    gravity = Gravity.BOTTOM
                    ellipsize = TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(-1, -2))
                addView(activity.copy(folderName, 12f).apply {
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(2) })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(menuButton("管理 ${item.name}") { bookmarkMenu(item, it) },
                LinearLayout.LayoutParams(activity.dp(48), activity.dp(48)))
        }, LinearLayout.LayoutParams(-1, -2))
    }

    private fun cover(url: String?) = FrameLayout(activity).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        setBackgroundColor(activity.getColor(R.color.paper))
        addView(ImageView(activity).apply {
            setImageResource(R.drawable.ic_library)
            setColorFilter(activity.getColor(R.color.muted))
            alpha = .72f
        }, FrameLayout.LayoutParams(activity.dp(26), activity.dp(26), Gravity.CENTER))
        if (url != null) {
            val image = ImageView(activity).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            addView(image, FrameLayout.LayoutParams(-1, -1))
            val target = WeakReference(image)
            app.covers.load(url) { target.get()?.setImageBitmap(it) }
        }
    }

    private fun folderFilters(folders: List<Folder>, currentFolder: Folder?) = LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, activity.dp(2), 0, activity.dp(12))
        addView(HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            isHorizontalFadingEdgeEnabled = true
            setFadingEdgeLength(activity.dp(12))
            val filters = LinearLayout(activity).apply {
                addView(folderTab("全部", null))
                addView(folderTab("未分组", FolderSelection(null)))
                folders.forEach { addView(folderTab(it.name, FolderSelection(it.id))) }
            }
            addView(filters)
            val restoreFocus = focusSelectedFolder
            focusSelectedFolder = false
            post {
                val selectedTab = (0 until filters.childCount).asSequence()
                    .map(filters::getChildAt).firstOrNull { it.isSelected }
                selectedTab?.let {
                    requestChildRectangleOnScreen(filters, Rect(it.left, it.top, it.right, it.bottom), true)
                    if (restoreFocus) it.requestFocus()
                }
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        currentFolder?.let { folder ->
            addView(menuButton("管理文件夹 ${folder.name}") { folderMenu(folder, it) },
                LinearLayout.LayoutParams(activity.dp(48), activity.dp(48)).apply { marginStart = activity.dp(4) })
        }
    }

    private fun folderTab(label: String, selection: FolderSelection?) = activity.action(label) {
        if (folderSelection != selection) {
            focusSelectedFolder = activity.currentFocus?.isInTouchMode == false
            folderSelection = selection
            show(Panel.BOOKMARKS)
        }
    }.apply {
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = activity.dp(3) }
        isSelected = folderSelection == selection
        maxWidth = activity.dp(180)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(activity.getColor(if (isSelected) R.color.accent_deep else R.color.muted))
        if (isSelected) {
            background = LayerDrawable(arrayOf(activity.pressable(), activity.shape(R.color.accent, 1))).apply {
                setLayerSize(1, activity.dp(22), activity.dp(2))
                setLayerGravity(1, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
                setLayerInsetBottom(1, activity.dp(3))
            }
        }
        setPadding(activity.dp(11), 0, activity.dp(11), activity.dp(3))
    }

    fun chooseBookmarkFolder(title: String, coverUrl: String?, confirm: (String?) -> Boolean): android.app.Dialog {
        var selection: String? = null
        val content = activity.column(0).apply {
            addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(cover(coverUrl).apply {
                    background = activity.shape(R.color.paper, 12)
                    clipToOutline = true
                }, LinearLayout.LayoutParams(activity.dp(64), activity.dp(54)))
                addView(activity.copy(title, 16f, emphasized = true).apply {
                    maxLines = 3
                    ellipsize = TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = activity.dp(12) })
            })
            folderPicker(null, 16) { selection = it }
        }
        return activity.appDialog("收藏菜谱", content) { confirm(selection) }
    }

    private fun editBookmark(item: Bookmark) {
        var selection = item.folderId
        val name = activity.appField(item.name)
        val form = activity.column(0).apply {
            formField("收藏名称", name)
            folderPicker(item.folderId, 16) { selection = it }
        }
        activity.appDialog("编辑收藏", form, positive = "保存") {
            try {
                store.editBookmarks { data ->
                    val folder = selection?.takeIf { id -> data.folders.any { it.id == id } }
                    data.edit(item.recipe.id, name.text.toString().trim(), folder)
                }
                show(Panel.BOOKMARKS)
                true
            } catch (error: Exception) {
                name.requestFocus()
                name.error = error.message ?: "无法保存收藏"
                false
            }
        }
    }

    private fun LinearLayout.folderPicker(initial: String?, top: Int, onPick: (String?) -> Unit) {
        var selected = initial
        val options = activity.column(5).apply {
            visibility = View.GONE
            background = activity.shape(R.color.surface, 13, outlined = true)
        }
        val button = activity.action("") {}.apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(activity.getColor(R.color.ink))
            background = activity.pressable(radius = 10, outlined = true)
            setPadding(activity.dp(12), activity.dp(5), activity.dp(12), activity.dp(5))
            compoundDrawablePadding = activity.dp(8)
            compoundDrawableTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_activated), intArrayOf()),
                intArrayOf(activity.getColor(R.color.accent_deep), activity.getColor(R.color.muted))
            )
        }
        fun expand(expanded: Boolean) {
            options.visibility = if (expanded) View.VISIBLE else View.GONE
            button.isActivated = expanded
            button.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0,
                if (expanded) R.drawable.ic_collapse else R.drawable.ic_expand, 0)
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                button.stateDescription = if (expanded) "已展开" else "已折叠"
            }
        }
        button.text = store.data.bookmarks.folders.firstOrNull { it.id == selected }?.name ?: "未分组"
        expand(false)
        button.setOnClickListener {
            if (options.visibility == View.VISIBLE) {
                expand(false)
                return@setOnClickListener
            }
            options.removeAllViews()
            (listOf(null) + store.data.bookmarks.folders).forEach { folder ->
                val label = folder?.name ?: "未分组"
                val item = AppMenuItem(label, selected = folder?.id == selected) {
                    selected = folder?.id
                    button.text = label
                    if (!button.isInTouchMode) button.requestFocus()
                    expand(false)
                    onPick(selected)
                }
                options.addView(activity.appMenuRow(item), LinearLayout.LayoutParams(-1, -2))
            }
            expand(true)
        }
        formField("收藏分组", button, top)
        addView(options, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(6) })
    }

    private fun folderMenu(folder: Folder, anchor: View) {
        activity.showAppMenu(anchor, listOf(
            AppMenuItem("文件夹改名") {
                activity.prompt("文件夹改名", folder.name, "文件夹名称") { name ->
                    store.editBookmarks { it.saveFolder(folder.id, name) }
                    show(Panel.BOOKMARKS)
                }
            },
            AppMenuItem("删除文件夹", destructive = true) {
                confirm("删除文件夹", "「${folder.name}」里的菜谱会移入未分组。") {
                    change(Panel.BOOKMARKS) { store.editBookmarks { it.removeFolder(folder.id) } }
                }
            }
        ))
    }

    private fun LinearLayout.scripts() {
        settingsSubpageHeading("用户脚本")
        val scripts = store.data.scripts
        hint("脚本可读取或修改网页内容并发起网络请求。请仅启用可信脚本，刷新网页后生效。")
        val builtin = runtime.builtin
        group("内置") {
            row(builtin.name, descriptions = "版本 ${builtin.version}",
                switch = RowSwitch("启用内置清理", scripts.builtinEnabled) { enabled ->
                    change(Panel.SCRIPTS) {
                        store.editScripts { if (enabled) it.useBuiltin(app.site.cleanupId) else it.copy(builtinEnabled = false) }
                    }
                }) { builtinMenu() }
            if (!scripts.builtinEnabled) {
                row("切回内置清理") {
                    change(Panel.SCRIPTS) { store.editScripts { it.useBuiltin(app.site.cleanupId) } }
                }
            }
        }
        group("自定义") {
            row("新建脚本") { editScript(null) }
            row("导入脚本") { transfers.chooseImport(LibraryKind.SCRIPTS) }
            if (scripts.entries.isEmpty()) itemNote("暂无自定义脚本")
            scripts.entries.forEach { script ->
                val info = buildList {
                    script.version?.let { add("版本 $it") }
                    script.source?.let { add("来源版本 ${it.version}") }
                    runtime.issues(script).takeIf { it.isNotEmpty() }?.let { add("兼容问题 · ${it.joinToString("、")}") }
                    runtime.lastError(script.id)?.let { add("上次运行错误 · $it") }
                }
                row(script.name, descriptions = info.joinToString("\n").ifBlank { null },
                    switch = RowSwitch("启用 ${script.name}", script.enabled) { enabled ->
                        change(Panel.SCRIPTS) { store.editScripts { it.toggle(script.id, enabled, app.site.cleanupId) } }
                    }) { scriptMenu(script) }
            }
        }
    }

    private fun builtinMenu() {
        val builtin = runtime.builtin
        activity.showAppChoices(builtin.name, listOf(
            AppMenuItem("查看源码") { viewCode(builtin) },
            AppMenuItem("复制为自定义脚本") {
                change(Panel.SCRIPTS) {
                    val copy = builtin.copy(id = UUID.randomUUID().toString(), name = builtin.name + "副本",
                        source = ScriptSource(builtin.id, checkNotNull(builtin.version)))
                    store.editScripts { it.save(copy, app.site.cleanupId) }
                }
            }
        ))
    }

    private fun scriptMenu(script: UserScript) {
        val entries = store.data.scripts.entries
        val index = entries.indexOfFirst { it.id == script.id }
        activity.showAppChoices(script.name, buildList {
            add(AppMenuItem("查看源码") { viewCode(script) })
            add(AppMenuItem("编辑") { editScript(script) })
            add(AppMenuItem("导出脚本") { transfers.chooseExport(LibraryKind.SCRIPTS, script.id) })
            if (index > 0) add(AppMenuItem("上移") {
                change(Panel.SCRIPTS) { store.editScripts { it.move(script.id, -1) } }
            })
            if (index >= 0 && index < entries.lastIndex) add(AppMenuItem("下移") {
                change(Panel.SCRIPTS) { store.editScripts { it.move(script.id, 1) } }
            })
            add(AppMenuItem("删除脚本", destructive = true) {
                confirm("删除脚本", "删除「${script.name}」及它的本地设置？") {
                    change(Panel.SCRIPTS) { store.editScripts { it.remove(script.id) } }
                }
            })
        })
    }

    private fun viewCode(script: UserScript) {
        val code = activity.copy(script.code, 14f).apply {
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        activity.appDialog(script.name, code, positive = "关闭", showCancel = false) { true }
    }

    private fun editScript(existing: UserScript?) {
        val name = activity.appField(existing?.name.orEmpty())
        val version = activity.appField(existing?.version.orEmpty())
        val code = activity.appField(existing?.code.orEmpty(), multi = true)
        val inputs = activity.column(0).apply {
            formField("脚本名称", name)
            formField("版本（可选）", version, 12)
            existing?.source?.let { addView(activity.copy("来源版本 ${it.version}", 14f)) }
            formField("JavaScript 源码", code, 12)
        }
        activity.appDialog(if (existing == null) "新建脚本" else "编辑脚本", inputs, positive = "保存") {
            val text = code.text.toString()
            val label = name.text.toString().trim()
            if (label.isBlank()) {
                name.requestFocus()
                name.error = "请输入脚本名称"
                return@appDialog false
            }
            try {
                require(text.isNotBlank()) { "请输入 JavaScript 源码" }
                ScriptMetadata.parse(text)
                val next = (existing ?: UserScript(name = label, code = text)).copy(
                    name = label, version = version.text.toString().trim().ifBlank { null }, code = text)
                store.editScripts { it.save(next, app.site.cleanupId) }
                show(Panel.SCRIPTS)
                true
            } catch (error: Exception) {
                code.requestFocus()
                code.error = error.message ?: "无法保存脚本"
                false
            }
        }
    }

    private fun change(destination: Panel?, edit: () -> Unit) {
        try {
            edit()
            show(destination)
        } catch (error: Exception) {
            show(destination)
            activity.notice(error.message ?: "无法保存")
        }
    }

    private fun confirm(title: String, message: String, action: () -> Unit) {
        activity.appDialog(title, activity.copy(message, 15f), positive = title, destructive = true) {
            action()
            true
        }
    }

    private fun LinearLayout.settingsSubpageHeading(title: String) {
        val touchSize = activity.dp(48)
        addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
            addView(ImageButton(activity).apply {
                setImageResource(R.drawable.ic_back)
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = "返回设置"
                backgroundTintList = null
                background = activity.pressable(radius = 24)
                setPadding(0, 0, 0, 0)
                buttonPressFeedback()
                setOnClickListener { show(Panel.SETTINGS) }
            }, LinearLayout.LayoutParams(touchSize, touchSize))
            addView(activity.copy(title, 26f, emphasized = true).apply {
                if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
            }, LinearLayout.LayoutParams(0, -2, 1f).apply {
                marginStart = activity.dp(8)
            })
        }, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = activity.dp(3)
            bottomMargin = activity.dp(8)
        })
    }

    private fun LinearLayout.heading(text: String, top: Boolean = true) {
        addView(activity.copy(text, if (top) 30f else 14f, emphasized = true).apply {
            if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
            if (!top) setTextColor(activity.getColor(R.color.muted))
            setPadding(0, activity.dp(if (top) 3 else 20), 0, activity.dp(8))
        })
    }

    private fun LinearLayout.hint(text: String) {
        addView(activity.copy(text, 14f).apply { setPadding(0, 0, 0, activity.dp(9)) })
    }

    private fun LinearLayout.group(title: String?, block: LinearLayout.() -> Unit) {
        title?.let { heading(it, false) }
        addView(activity.column(0).apply {
            background = activity.shape(R.color.surface, 24)
            clipToOutline = true
            setPadding(activity.dp(1), activity.dp(1), activity.dp(1), activity.dp(1))
            block()
        }, LinearLayout.LayoutParams(-1, -2))
    }

    private fun LinearLayout.sectionDivider() {
        if (childCount > 0) addView(activity.divider(), LinearLayout.LayoutParams(-1, activity.dp(1)))
    }

    private fun LinearLayout.itemNote(text: String) {
        sectionDivider()
        addView(activity.copy(text, 14f).apply {
            setPadding(activity.dp(13), activity.dp(13), activity.dp(13), activity.dp(13))
        })
    }

    private data class RowSwitch(val label: String, val enabled: Boolean, val action: (Boolean) -> Unit)

    private fun LinearLayout.row(
        label: String,
        descriptions: String? = null,
        switch: RowSwitch? = null,
        openRow: () -> Unit
    ) {
        sectionDivider()
        val layout = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        val labels = activity.column(0).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(activity.copy(label, 16f, emphasized = true))
            descriptions?.let { addView(activity.copy(it, 13f)) }
        }
        val item = LinearLayout(activity).apply {
            isFocusable = true
            contentDescription = if (descriptions == null) label else "$label，$descriptions"
            buttonRole()
            minimumHeight = activity.dp(54)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(activity.dp(12), activity.dp(8), activity.dp(10), activity.dp(8))
            addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ImageView(activity).apply {
                setImageResource(R.drawable.ic_next)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(activity.dp(18), activity.dp(18)))
            setOnClickListener { openRow() }
            background = activity.pressable(R.color.surface, 6)
        }
        layout.addView(item, LinearLayout.LayoutParams(0, -2, 1f))
        switch?.let { state ->
            layout.addView(Switch(activity).apply {
                contentDescription = state.label
                isChecked = state.enabled
                minWidth = activity.dp(56)
                minHeight = activity.dp(54)
                gravity = Gravity.CENTER
                setPadding(activity.dp(5), 0, activity.dp(10), 0)
                background = activity.pressable(radius = 8)
                setOnCheckedChangeListener { _, value -> state.action(value) }
            }, LinearLayout.LayoutParams(-2, -2))
        }
        addView(layout)
    }

    private fun menuButton(label: String, onClick: (View) -> Unit) = ImageButton(activity).apply {
        setImageResource(R.drawable.ic_more)
        setColorFilter(activity.getColor(R.color.muted))
        contentDescription = label
        backgroundTintList = null
        background = activity.pressable(radius = 12, activeColor = R.color.accent_soft)
        setPadding(0, 0, 0, 0)
        buttonPressFeedback()
        setOnClickListener { onClick(it) }
    }

    private fun LinearLayout.toggle(label: String, description: String, enabled: Boolean, action: (Boolean) -> Unit) {
        sectionDivider()
        val titleSize = 16f
        val captionStart = label.length + 1
        val textWithDescription = SpannableString("$label\n$description").apply {
            val flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            setSpan(StyleSpan(Typeface.BOLD), 0, label.length, flags)
            setSpan(RelativeSizeSpan(13f / titleSize), captionStart, length, flags)
            setSpan(ForegroundColorSpan(activity.getColor(R.color.muted)), captionStart, length, flags)
        }
        addView(Switch(activity).apply {
            text = textWithDescription
            textSize = titleSize
            isChecked = enabled
            minHeight = activity.dp(54)
            switchPadding = activity.dp(12)
            setTextColor(activity.getColor(R.color.ink))
            setLineSpacing(activity.dp(3).toFloat(), 1f)
            setPadding(activity.dp(12), activity.dp(8), activity.dp(10), activity.dp(8))
            background = activity.pressable(radius = 8)
            setOnCheckedChangeListener { _, value -> action(value) }
        }, LinearLayout.LayoutParams(-1, -2))
    }
}
