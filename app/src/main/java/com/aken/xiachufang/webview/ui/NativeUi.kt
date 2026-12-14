package com.aken.xiachufang.webview.ui

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.StateListAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.aken.xiachufang.webview.R
import com.aken.xiachufang.webview.sites.RecipePage
import kotlin.math.roundToInt

internal fun Context.dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

internal fun Context.shape(color: Int, radius: Int, outlined: Boolean = false) =
    GradientDrawable().apply {
        setColor(getColor(color))
        cornerRadius = dp(radius).toFloat()
        if (outlined) setStroke(dp(1), getColor(R.color.line))
    }

internal fun Context.pressable(
    color: Int = android.R.color.transparent,
    radius: Int = 12,
    outlined: Boolean = false,
    activeColor: Int = color
): RippleDrawable {
    val onDark = color == R.color.accent || color == R.color.danger
    val base = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), shape(color, radius).apply {
            setStroke(dp(2), getColor(if (onDark) R.color.surface else R.color.accent_deep))
        })
        fun plate(fill: Int) = shape(fill, radius).apply {
            if (outlined) setStroke(dp(1), getColor(R.color.field_border))
        }
        addState(intArrayOf(android.R.attr.state_activated), plate(activeColor))
        addState(intArrayOf(), plate(color))
    }
    return RippleDrawable(
        ColorStateList.valueOf(getColor(if (onDark) R.color.ripple_on_dark else R.color.ripple)),
        base, shape(android.R.color.white, radius)
    )
}

internal fun View.buttonPressFeedback() {
    fun scale(value: Float, millis: Long) = ObjectAnimator.ofPropertyValuesHolder(
        this, PropertyValuesHolder.ofFloat(View.SCALE_X, value), PropertyValuesHolder.ofFloat(View.SCALE_Y, value)
    ).apply {
        duration = millis
        interpolator = PathInterpolator(.23f, 1f, .32f, 1f)
    }
    stateListAnimator = StateListAnimator().apply {
        addState(intArrayOf(android.R.attr.state_enabled, android.R.attr.state_pressed), scale(.97f, 110))
        addState(intArrayOf(), scale(1f, 150))
    }
}

internal fun View.buttonRole() {
    accessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = Button::class.java.name
        }
    }
}

internal fun MainActivity.primaryAction(label: String, destructive: Boolean = false, click: () -> Unit) =
    action(label, click).apply {
        minWidth = dp(76)
        minimumWidth = dp(76)
        background = pressable(if (destructive) R.color.danger else R.color.accent)
        setTextColor(getColor(R.color.surface))
        setPadding(dp(16), dp(6), dp(16), dp(6))
    }

internal fun Context.pastelBackdrop() = GradientDrawable(
    GradientDrawable.Orientation.TL_BR,
    intArrayOf(getColor(R.color.peach), getColor(R.color.paper), getColor(R.color.ice))
)

internal fun Context.divider() = View(this).apply { setBackgroundColor(getColor(R.color.line)) }

internal fun recipeTitle(page: RecipePage, label: String?) = label.orEmpty().substringBefore('_')
    .replace(Regex("""^【步骤图】|^〖步骤图〗|[ _-]+下厨房$"""), "")
    .trim().ifBlank { "菜谱 ${page.id}" }

internal fun Context.column(padding: Int = 20) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(padding), dp(padding), dp(padding), dp(padding))
}

internal fun Context.copy(text: String, size: Float, emphasized: Boolean = false) = TextView(this).apply {
    this.text = text
    textSize = size
    setTextColor(getColor(if (emphasized) R.color.ink else R.color.muted))
    if (emphasized) setTypeface(typeface, Typeface.BOLD)
    setLineSpacing(dp(3).toFloat(), 1f)
}

internal fun MainActivity.prompt(title: String, initial: String = "", label: String = title, save: (String) -> Unit) {
    val input = appField(initial)
    val form = column(0).apply { formField(label, input) }
    appDialog(title, form, positive = if (initial.isBlank()) "确定" else "保存") {
        try {
            val value = input.text.toString().trim()
            require(value.isNotBlank()) { "请输入$label" }
            save(value)
            true
        } catch (error: Exception) {
            input.requestFocus()
            input.error = error.message ?: "无法保存"
            false
        }
    }
}
