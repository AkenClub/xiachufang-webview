package com.aken.xiachufang.webview.ui

import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import com.aken.xiachufang.webview.R

internal data class AppMenuItem(
    val label: String,
    val selected: Boolean = false,
    val destructive: Boolean = false,
    val select: () -> Unit
)

internal fun MainActivity.showAppMenu(anchor: View, entries: List<AppMenuItem>) {
    val popup = PopupWindow(this).apply {
        isFocusable = true
        isOutsideTouchable = true
        elevation = dp(8).toFloat()
        setBackgroundDrawable(shape(R.color.surface, 18))
    }
    val rows = column(6)
    entries.forEach { item ->
        rows.addView(appMenuRow(item) {
            popup.dismiss()
            item.select()
        }, LinearLayout.LayoutParams(-1, -2))
    }
    popup.contentView = ScrollView(this).apply { addView(rows) }
    popup.width = dp(192)
    popup.height = minOf(dp(entries.size * 52 + 12), dp(320), popup.getMaxAvailableHeight(anchor, dp(5)))
    popup.setOnDismissListener { anchor.isActivated = false }
    anchor.isActivated = true
    popup.showAsDropDown(anchor, 0, dp(5), Gravity.END)
}

internal fun MainActivity.appMenuRow(item: AppMenuItem, click: () -> Unit = item.select) =
    action(item.label, click).apply {
        isSelected = item.selected
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        textSize = 15f
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        val color = when {
            item.destructive -> R.color.danger
            item.selected -> R.color.accent_deep
            else -> R.color.ink
        }
        setTextColor(getColor(color))
        background = pressable(if (item.selected) R.color.accent_soft else android.R.color.transparent, 10)
        setPadding(dp(12), dp(4), dp(12), dp(4))
        if (item.selected) {
            setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_check, 0)
            compoundDrawablePadding = dp(8)
        }
    }

internal fun MainActivity.showAppChoices(title: String, entries: List<AppMenuItem>) {
    val rows = column(0)
    val dialog = appDialog(title, rows, positive = null) { true }
    entries.forEach { item ->
        rows.addView(appMenuRow(item) {
            dialog.dismiss()
            item.select()
        }, LinearLayout.LayoutParams(-1, -2))
    }
}

internal fun MainActivity.appDialog(
    title: String,
    content: View,
    positive: String? = "确定",
    showCancel: Boolean = true,
    destructive: Boolean = false,
    confirm: () -> Boolean
): Dialog {
    val dialog = Dialog(this).apply { requestWindowFeature(Window.FEATURE_NO_TITLE) }
    val sheet = column(20).apply {
        background = shape(R.color.surface, 24)
        val heading = copy(title, 22f, emphasized = true).apply {
            isFocusableInTouchMode = true
            if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        }
        addView(heading)
        addView(ScrollView(this@appDialog).apply {
            isFillViewport = false
            addView(content)
        }, LinearLayout.LayoutParams(-1, -2, 1f).apply {
            topMargin = dp(14)
        })
        if (showCancel || positive != null) {
            addView(LinearLayout(this@appDialog).apply {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                if (showCancel) addView(action("取消") { dialog.cancel() },
                    LinearLayout.LayoutParams(-2, -2).apply {
                        if (positive != null) marginEnd = dp(8)
                    })
                if (positive != null) addView(primaryAction(positive, destructive) {
                    if (confirm()) dialog.dismiss()
                })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        }
        heading.requestFocus()
    }
    dialog.setContentView(sheet)
    dialog.window?.apply {
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        setDimAmount(.31f)
        setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }
    dialog.show()
    val width = (resources.displayMetrics.widthPixels - dp(36)).coerceIn(1, dp(420))
    dialog.window?.setLayout(width, -2)
    return dialog
}

internal fun MainActivity.appField(value: String = "", multi: Boolean = false) =
    EditText(this).apply {
        setSingleLine(!multi)
        setText(value)
        if (multi) {
            gravity = Gravity.TOP or Gravity.START
            typeface = Typeface.MONOSPACE
            minLines = 6
            maxLines = 14
        }
        setTextColor(getColor(R.color.ink))
        minimumHeight = dp(48)
        setSelectAllOnFocus(!multi && value.isNotEmpty())
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), shape(android.R.color.transparent, 10).apply {
                setStroke(dp(2), getColor(R.color.accent))
            })
            addState(intArrayOf(), shape(android.R.color.transparent, 10).apply {
                setStroke(dp(1), getColor(R.color.field_border))
            })
        }
        setPadding(dp(12), dp(10), dp(12), dp(10))
    }

internal fun LinearLayout.formField(label: String, input: View, top: Int = 0) {
    if (input.id == View.NO_ID) input.id = View.generateViewId()
    addView(context.copy(label, 14f, emphasized = true).apply {
        labelFor = input.id
    }, LinearLayout.LayoutParams(-1, -2).apply {
        topMargin = context.dp(top)
        bottomMargin = context.dp(6)
    })
    addView(input, LinearLayout.LayoutParams(-1, -2))
}
