package com.aken.xiachufang.webview.ui

import android.content.res.ColorStateList
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.view.View.MeasureSpec
import android.widget.Button
import android.widget.LinearLayout
import com.aken.xiachufang.webview.R

internal class BrowserControls(
    private val activity: MainActivity,
    onBrowse: () -> Unit,
    onLibrary: () -> Unit,
    onMore: (View) -> Unit
) {
    private val browse = navButton("浏览", R.drawable.ic_browser) { onBrowse() }
    private val library = navButton("收藏夹", R.drawable.ic_library) { onLibrary() }
    private val more = navButton("更多", R.drawable.ic_more, onMore)
    val bottomMargin = activity.dp(11)
    private val dockHeight = activity.dp(60)
    val view: LinearLayout = object : LinearLayout(activity) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtMost(activity.dp(288))
            super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightMeasureSpec)
        }
    }.apply {
        background = activity.shape(R.color.dock_surface, 30)
        minimumHeight = dockHeight
        elevation = activity.dp(2).toFloat()
        gravity = Gravity.CENTER_VERTICAL
        setPadding(activity.dp(8), activity.dp(6), activity.dp(8), activity.dp(6))
        listOf(browse, library, more).forEach { button ->
            addView(button, LinearLayout.LayoutParams(0, -2, 1f).apply {
                marginStart = activity.dp(4)
                marginEnd = activity.dp(4)
            })
        }
    }

    fun contentInset(): Int = bottomMargin + maxOf(view.measuredHeight, dockHeight) + activity.dp(8)

    fun update(panel: MainActivity.Panel?) {
        view.visibility = if (panel == MainActivity.Panel.START) View.GONE else View.VISIBLE
        browse.isSelected = panel == null
        library.isSelected = panel == MainActivity.Panel.BOOKMARKS
        more.isSelected = panel != null && panel != MainActivity.Panel.BOOKMARKS
    }

    private fun navButton(label: String, icon: Int, onClick: (View) -> Unit): Button =
        activity.action(label) {}.apply {
            setOnClickListener { onClick(it) }
            gravity = Gravity.CENTER
            textSize = 12f
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_selected), activity.pressable(R.color.accent_soft, 20))
                addState(intArrayOf(android.R.attr.state_activated), activity.pressable(R.color.accent_soft, 20))
                addState(intArrayOf(), activity.pressable(radius = 20))
            }
            setPadding(activity.dp(2), activity.dp(3), activity.dp(2), activity.dp(3))
            compoundDrawablePadding = activity.dp(2)
            val colors = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf(android.R.attr.state_activated), intArrayOf()),
                intArrayOf(
                    activity.getColor(R.color.accent_deep),
                    activity.getColor(R.color.accent_deep),
                    activity.getColor(R.color.muted)
                )
            )
            setTextColor(colors)
            val glyph = activity.getDrawable(icon)?.mutate()
            glyph?.setBounds(0, 0, activity.dp(20), activity.dp(20))
            setCompoundDrawablesRelative(null, glyph, null, null)
            compoundDrawableTintList = colors
        }
}
