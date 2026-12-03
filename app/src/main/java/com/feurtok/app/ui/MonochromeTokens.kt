package com.feurtok.app.ui

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.roundToInt

/**
 * Material 3 Expressive monochrome dark design system (matching FeurTube & FeurStagram).
 * Pure dark surfaces, white as the only accent, connected list groups with 3dp gaps.
 */
object MonochromeTokens {
    const val SURFACE = 0xFF0E0E0E.toInt()
    const val SURFACE_CONTAINER = 0xFF1B1B1B.toInt()
    const val SURFACE_CONTAINER_HIGH = 0xFF262626.toInt()
    const val ON_SURFACE = 0xFFF4F4F4.toInt()
    const val ON_SURFACE_VARIANT = 0xFFABABAB.toInt()
    const val OUTLINE = 0xFF757575.toInt()
    const val OUTLINE_VARIANT = 0xFF3A3A3A.toInt()
    const val PRIMARY = 0xFFFFFFFF.toInt()
    const val ON_PRIMARY = 0xFF101010.toInt()
    const val RIPPLE = 0x26FFFFFF

    const val CORNER_XL_DP = 28f
    const val CORNER_L_DP = 24f
    const val CORNER_JOINT_DP = 4f
    const val CORNER_FULL_DP = 200f
    const val ROW_GAP_DP = 3

    fun dp(context: Context, value: Float): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            context.resources.displayMetrics,
        ).roundToInt()

    fun dpF(context: Context, value: Float): Float =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            context.resources.displayMetrics,
        )

    fun roundedSurface(
        context: Context,
        fillColor: Int,
        topRadiusDp: Float,
        bottomRadiusDp: Float,
        strokeColor: Int = Color.TRANSPARENT,
        strokeWidthDp: Float = 0f,
    ): Drawable {
        val top = dpF(context, topRadiusDp)
        val bottom = dpF(context, bottomRadiusDp)
        val shape = GradientDrawable().apply {
            setColor(fillColor)
            cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
            if (strokeWidthDp > 0f && strokeColor != Color.TRANSPARENT) {
                setStroke(dp(context, strokeWidthDp), strokeColor)
            }
        }
        val mask = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
        }
        return RippleDrawable(ColorStateList.valueOf(RIPPLE), shape, mask)
    }

    fun cardBackground(
        context: Context,
        fillColor: Int = SURFACE_CONTAINER,
        radiusDp: Float = CORNER_XL_DP,
        strokeColor: Int = OUTLINE_VARIANT,
        strokeWidthDp: Float = 1f,
    ): GradientDrawable = GradientDrawable().apply {
        setColor(fillColor)
        cornerRadius = dpF(context, radiusDp)
        if (strokeWidthDp > 0f && strokeColor != Color.TRANSPARENT) {
            setStroke(dp(context, strokeWidthDp), strokeColor)
        }
    }

    /**
     * Applies Feur's connected list geometry: 24dp outer corners, 4dp inner joints, 3dp gaps.
     */
    fun sealGroup(context: Context, group: LinearLayout, fillColor: Int = SURFACE_CONTAINER) {
        val count = group.childCount
        val gapPx = dp(context, ROW_GAP_DP.toFloat())
        for (i in 0 until count) {
            val child = group.getChildAt(i)
            val topR = if (i == 0) CORNER_L_DP else CORNER_JOINT_DP
            val bottomR = if (i == count - 1) CORNER_L_DP else CORNER_JOINT_DP
            child.background = roundedSurface(context, fillColor, topR, bottomR)
            val lp = (child.layoutParams as? LinearLayout.LayoutParams)
                ?: LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            lp.topMargin = if (i == 0) 0 else gapPx
            child.layoutParams = lp
        }
    }

    fun makeHeadline(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text
        setTextColor(ON_SURFACE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        letterSpacing = -0.02f
    }

    fun makeTitleLarge(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text
        setTextColor(ON_SURFACE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        letterSpacing = -0.01f
    }

    fun makeBody(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text
        setTextColor(ON_SURFACE_VARIANT)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        setLineSpacing(0f, 1.2f)
    }

    fun makeSectionLabel(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text
        setTextColor(ON_SURFACE_VARIANT)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        letterSpacing = 0.01f
        setPadding(dp(context, 4f), dp(context, 18f), dp(context, 4f), dp(context, 8f))
    }

    fun makePillButton(
        context: Context,
        text: String,
        style: ButtonStyle,
        onClick: () -> Unit,
    ): TextView {
        val (bg, fg, stroke) = when (style) {
            ButtonStyle.FILLED -> Triple(PRIMARY, ON_PRIMARY, Color.TRANSPARENT)
            ButtonStyle.TONAL -> Triple(SURFACE_CONTAINER_HIGH, ON_SURFACE, Color.TRANSPARENT)
            ButtonStyle.OUTLINED -> Triple(Color.TRANSPARENT, ON_SURFACE, OUTLINE_VARIANT)
        }
        return TextView(context).apply {
            this.text = text
            setTextColor(fg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            minHeight = dp(context, 52f)
            setPadding(dp(context, 20f), dp(context, 12f), dp(context, 20f), dp(context, 12f))
            background = roundedSurface(
                context = context,
                fillColor = bg,
                topRadiusDp = CORNER_FULL_DP,
                bottomRadiusDp = CORNER_FULL_DP,
                strokeColor = stroke,
                strokeWidthDp = if (stroke == Color.TRANSPARENT) 0f else 1f,
            )
            stateListAnimator = null
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    fun makeNavRow(
        context: Context,
        title: String,
        summary: String,
        leadingGlyph: String,
        onClick: () -> Unit,
    ): LinearLayout {
        val row = createBaseRow(context)
        val glyph = TextView(context).apply {
            text = leadingGlyph
            setTextColor(ON_SURFACE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(context, 32f), dp(context, 32f)).apply {
                marginEnd = dp(context, 14f)
            }
        }
        val textCol = createLabelColumn(context, title, summary)
        val chevron = TextView(context).apply {
            text = "›"
            setTextColor(ON_SURFACE_VARIANT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setPadding(dp(context, 12f), 0, 0, 0)
        }
        row.addView(glyph)
        row.addView(textCol)
        row.addView(chevron)
        row.setOnClickListener { onClick() }
        return row
    }

    fun makeSwitchRow(
        context: Context,
        title: String,
        summary: String,
        initialChecked: Boolean,
        enabled: Boolean = true,
        onChanged: (Boolean) -> Boolean,
    ): LinearLayout {
        val row = createBaseRow(context)
        val textCol = createLabelColumn(context, title, summary)
        val sw = ExpressiveSwitch(context).apply {
            isChecked = initialChecked
            isEnabled = enabled
        }
        row.addView(textCol)
        row.addView(sw)

        if (!enabled) {
            row.alpha = 0.38f
            row.isClickable = false
            row.isFocusable = false
        } else {
            row.setOnClickListener {
                val target = !sw.isChecked
                if (onChanged(target)) {
                    sw.setChecked(target, animate = true)
                }
            }
        }
        return row
    }

    fun makeRadioRow(
        context: Context,
        title: String,
        summary: String,
        selected: Boolean,
        enabled: Boolean = true,
        onSelect: () -> Unit,
    ): LinearLayout {
        val row = createBaseRow(context)
        val textCol = createLabelColumn(context, title, summary)
        val radio = RadioButton(context).apply {
            isChecked = selected
            isClickable = false
            isFocusable = false
            isEnabled = enabled
            buttonTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(PRIMARY, OUTLINE),
            )
        }
        row.addView(textCol)
        row.addView(radio)
        if (!enabled) {
            row.alpha = 0.38f
            row.isClickable = false
            row.isFocusable = false
        } else {
            row.setOnClickListener { onSelect() }
        }
        return row
    }

    private fun createBaseRow(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(context, 64f)
        setPadding(dp(context, 20f), dp(context, 14f), dp(context, 16f), dp(context, 14f))
        isClickable = true
        isFocusable = true
    }

    private fun createLabelColumn(context: Context, title: String, summary: String): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(context).apply {
                text = title
                setTextColor(ON_SURFACE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            })
            if (summary.isNotBlank()) {
                addView(TextView(context).apply {
                    text = summary
                    setTextColor(ON_SURFACE_VARIANT)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setPadding(0, dp(context, 2f), 0, 0)
                })
            }
        }

    fun styleFullscreenWindow(window: Window) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
    }

    fun applyEdgeToEdgePadding(view: View, extraHorizontalDp: Float = 0f, extraVerticalDp: Float = 0f) {
        val hPx = dp(view.context, extraHorizontalDp)
        val vPx = dp(view.context, extraVerticalDp)
        ViewCompat.setOnApplyWindowInsetsListener(view) { target, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            target.setPadding(
                bars.left + hPx,
                bars.top + vPx,
                bars.right + hPx,
                bars.bottom + vPx,
            )
            insets
        }
        ViewCompat.requestApplyInsets(view)
    }

    fun applyGrayscale(view: View, enabled: Boolean) {
        if (enabled) {
            val matrix = ColorMatrix().apply { setSaturation(0f) }
            val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) }
            view.setLayerType(View.LAYER_TYPE_HARDWARE, paint)
        } else {
            view.setLayerType(View.LAYER_TYPE_NONE, null)
        }
    }

    fun showMonochromeCard(
        context: Context,
        title: String,
        body: String,
        primaryLabel: String,
        secondaryLabel: String? = null,
        onPrimary: () -> Unit,
        onSecondary: (() -> Unit)? = null,
    ): Dialog {
        val dialog = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val backdrop = FrameLayout(context).apply {
            setBackgroundColor(0xCC000000.toInt())
            isClickable = true
        }
        applyEdgeToEdgePadding(backdrop, extraHorizontalDp = 24f, extraVerticalDp = 24f)

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBackground(context, SURFACE_CONTAINER, CORNER_XL_DP, OUTLINE_VARIANT, 1f)
            setPadding(dp(context, 24f), dp(context, 24f), dp(context, 24f), dp(context, 20f))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            )
        }

        card.addView(makeTitleLarge(context, title))
        card.addView(makeBody(context, body).apply {
            setPadding(0, dp(context, 12f), 0, dp(context, 20f))
        })

        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        val gap = dp(context, 8f)
        if (secondaryLabel != null) {
            val secBtn = makePillButton(context, secondaryLabel, ButtonStyle.OUTLINED) {
                dialog.dismiss()
                onSecondary?.invoke()
            }
            actions.addView(secBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = gap
            })
        }
        val priBtn = makePillButton(context, primaryLabel, ButtonStyle.FILLED) {
            dialog.dismiss()
            onPrimary()
        }
        actions.addView(priBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(actions)

        backdrop.addView(card)
        dialog.setContentView(backdrop)
        dialog.window?.let { window ->
            styleFullscreenWindow(window)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }
        }
        dialog.show()
        return dialog
    }

    enum class ButtonStyle {
        FILLED,
        TONAL,
        OUTLINED,
    }
}
