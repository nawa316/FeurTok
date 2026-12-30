package com.feurtok.app.ui

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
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
 * Apple Liquid Glass (Dark Mode Comfortable) design system for FeurTok Android native UI.
 *
 * Combines cool-obsidian ambient canvases, translucent frosted glass layers with inner
 * top specular highlights, luminous 1dp hairline borders, soft shadows, and pure-white
 * monochrome restraint. Baseline LayerDrawable rendering works identically across API 26–35,
 * with guarded progressive window blur enhancement on Android 12+ (API 31+).
 */
object MonochromeTokens {
    // Ambient obsidian canvas tokens
    const val SURFACE: Int = 0xFF080A0F.toInt()
    const val SURFACE_AMBIENT: Int = 0xFF0D1119.toInt()
    const val CANVAS_DEEP: Int = 0xFF07080B.toInt()

    // Translucent frosted glass surface tokens
    const val GLASS_CHROME: Int = 0xC20E1118.toInt()
    const val GLASS_FILL_CHROME: Int = 0xD90E1118.toInt()
    const val SURFACE_CONTAINER: Int = 0x9E161A24.toInt()
    const val SURFACE_CONTAINER_HIGH: Int = 0xB8202634.toInt()
    const val GLASS_FILL: Int = 0xB8181C26.toInt()
    const val GLASS_FILL_ELEVATED: Int = 0xCC222836.toInt()
    const val GLASS_FLOAT: Int = 0xC72C3446.toInt()
    const val GLASS_SCRIM: Int = 0xBD05070B.toInt()

    // Luminous specular borders & inner highlights
    const val OUTLINE_VARIANT: Int = 0x24FFFFFF
    const val OUTLINE: Int = 0x3DFFFFFF
    const val GLASS_BORDER: Int = 0x2EFFFFFF
    const val GLASS_BORDER_STRONG: Int = 0x42FFFFFF
    const val GLASS_SPECULAR_TOP: Int = 0x38FFFFFF
    const val GLASS_SPECULAR_MID: Int = 0x0DFFFFFF
    const val GLASS_SPECULAR_BOTTOM: Int = 0x08FFFFFF

    // High-contrast WCAG AA/AAA monochrome ink tokens
    const val ON_SURFACE: Int = 0xFFF2F5FA.toInt()
    const val ON_SURFACE_VARIANT: Int = 0xFFB2BAC8.toInt()
    const val ON_SURFACE_MUTED: Int = 0xFF8A93A5.toInt()
    const val PRIMARY: Int = 0xFFFFFFFF.toInt()
    const val ON_PRIMARY: Int = 0xFF0B0E14.toInt()
    const val RIPPLE: Int = 0x29FFFFFF

    // Soft shadow tint tokens (API 28+)
    const val SHADOW_SPOT: Int = 0x99000000.toInt()
    const val SHADOW_AMBIENT: Int = 0x66000000.toInt()

    // Corner radii & connected-group spacing
    const val CORNER_XL_DP = 28f
    const val CORNER_L_DP = 24f
    const val CORNER_M_DP = 18f
    const val CORNER_S_DP = 14f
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

    /**
     * Subtle cool-obsidian ambient backdrop so translucent frosted glass surfaces have
     * natural depth while remaining easy on the eyes in dark mode.
     */
    fun ambientCanvasBackground(context: Context): Drawable = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(SURFACE_AMBIENT, SURFACE, CANVAS_DEEP),
    )

    /**
     * Translucent Liquid Glass chrome bar drawable for top/bottom navigation chrome.
     */
    fun glassChromeBarBackground(context: Context, isBottomBar: Boolean = false): Drawable {
        val base = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            if (isBottomBar) {
                intArrayOf(GLASS_FILL_CHROME, GLASS_CHROME)
            } else {
                intArrayOf(GLASS_CHROME, GLASS_FILL_CHROME)
            },
        )
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                if (isBottomBar) 0x18FFFFFF else 0x14FFFFFF,
                Color.TRANSPARENT,
                if (isBottomBar) 0x05FFFFFF else 0x0AFFFFFF,
            ),
        )
        return ZeroPaddingLayerDrawable(arrayOf(base, sheen))
    }

    /**
     * Builds a multi-layered Apple Liquid Glass surface (universal API 26–35):
     *  - Layer 0: Translucent vertical dark-glass fill
     *  - Layer 1: Inner top-to-bottom specular highlight sheen (inset 1px)
     *  - Layer 2: Luminous hairline border
     * Optionally wrapped in a crisp white RippleDrawable when [clickable] is true.
     */
    fun glassSurface(
        context: Context,
        fillColor: Int = SURFACE_CONTAINER,
        topRadiusDp: Float = CORNER_L_DP,
        bottomRadiusDp: Float = CORNER_L_DP,
        strokeColor: Int = OUTLINE_VARIANT,
        strokeWidthDp: Float = 1f,
        specularTopColor: Int = GLASS_SPECULAR_TOP,
        clickable: Boolean = true,
    ): Drawable {
        val top = dpF(context, topRadiusDp)
        val bottom = dpF(context, bottomRadiusDp)
        val radii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)

        val content = buildGlassLayerDrawable(
            context = context,
            fillColor = fillColor,
            radii = radii,
            strokeColor = strokeColor,
            strokeWidthDp = strokeWidthDp,
            specularTopColor = specularTopColor,
        )
        if (!clickable) return content

        val mask = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadii = radii
        }
        return RippleDrawable(ColorStateList.valueOf(RIPPLE), content, mask)
    }

    /**
     * Non-ripple Liquid Glass card background for dialogs, status cards, inputs, and floating pills.
     */
    fun glassCardBackground(
        context: Context,
        fillColor: Int = GLASS_FILL_ELEVATED,
        radiusDp: Float = CORNER_XL_DP,
        strokeColor: Int = OUTLINE,
        strokeWidthDp: Float = 1f,
        specularTopColor: Int = GLASS_SPECULAR_TOP,
    ): Drawable = glassSurface(
        context = context,
        fillColor = fillColor,
        topRadiusDp = radiusDp,
        bottomRadiusDp = radiusDp,
        strokeColor = strokeColor,
        strokeWidthDp = strokeWidthDp,
        specularTopColor = specularTopColor,
        clickable = false,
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
        val radii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)

        // Solid white PRIMARY pills or fully transparent hit targets use a crisp single-layer shape.
        if (fillColor == PRIMARY || (fillColor == Color.TRANSPARENT && strokeWidthDp <= 0f)) {
            val shape = GradientDrawable().apply {
                setColor(fillColor)
                cornerRadii = radii
                if (strokeWidthDp > 0f && strokeColor != Color.TRANSPARENT) {
                    setStroke(dp(context, strokeWidthDp).coerceAtLeast(1), strokeColor)
                }
            }
            val mask = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadii = radii
            }
            return RippleDrawable(ColorStateList.valueOf(RIPPLE), shape, mask)
        }

        val resolvedFill = if (fillColor == Color.TRANSPARENT) 0x26161A24 else fillColor
        val resolvedStroke = if (strokeColor != Color.TRANSPARENT) strokeColor else OUTLINE_VARIANT
        val resolvedStrokeDp = if (strokeWidthDp > 0f) strokeWidthDp else 1f
        return glassSurface(
            context = context,
            fillColor = resolvedFill,
            topRadiusDp = topRadiusDp,
            bottomRadiusDp = bottomRadiusDp,
            strokeColor = resolvedStroke,
            strokeWidthDp = resolvedStrokeDp,
            clickable = true,
        )
    }

    fun cardBackground(
        context: Context,
        fillColor: Int = SURFACE_CONTAINER,
        radiusDp: Float = CORNER_XL_DP,
        strokeColor: Int = OUTLINE_VARIANT,
        strokeWidthDp: Float = 1f,
    ): Drawable = glassCardBackground(
        context = context,
        fillColor = fillColor,
        radiusDp = radiusDp,
        strokeColor = strokeColor,
        strokeWidthDp = strokeWidthDp,
    )

    /**
     * Applies soft layered elevation shadows with API 28+ custom spot/ambient shadow tints.
     */
    fun applySoftShadow(view: View, elevationDp: Float) {
        view.elevation = dpF(view.context, elevationDp)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            view.outlineSpotShadowColor = SHADOW_SPOT
            view.outlineAmbientShadowColor = SHADOW_AMBIENT
        }
    }

    /**
     * Guarded progressive window blur for Android 12+ (API 31+).
     * Safely no-ops on Android API 26–30 and devices that disable cross-window blur.
     */
    fun applyWindowBlurIfSupported(
        window: Window,
        blurBehindRadiusPx: Int = 28,
        backgroundBlurRadiusPx: Int = 0,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                if (blurBehindRadiusPx > 0) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    val attrs = window.attributes
                    attrs.blurBehindRadius = blurBehindRadiusPx
                    window.attributes = attrs
                }
                if (backgroundBlurRadiusPx > 0) {
                    window.setBackgroundBlurRadius(backgroundBlurRadiusPx)
                }
            } catch (_: Throwable) {
                // Gracefully fall back to multi-layer translucent glass drawables.
            }
        }
    }

    /**
     * Applies Feur's connected list geometry with Apple Liquid Glass layers:
     * 24dp outer corners, 4dp inner joints, 3dp gaps, luminous hairline borders, and top sheen.
     */
    fun sealGroup(context: Context, group: LinearLayout, fillColor: Int = SURFACE_CONTAINER) {
        val count = group.childCount
        val gapPx = dp(context, ROW_GAP_DP.toFloat())
        for (i in 0 until count) {
            val child = group.getChildAt(i)
            val topR = if (i == 0) CORNER_L_DP else CORNER_JOINT_DP
            val bottomR = if (i == count - 1) CORNER_L_DP else CORNER_JOINT_DP
            child.background = glassSurface(
                context = context,
                fillColor = fillColor,
                topRadiusDp = topR,
                bottomRadiusDp = bottomR,
                strokeColor = OUTLINE_VARIANT,
                strokeWidthDp = 1f,
                specularTopColor = if (i == 0) GLASS_SPECULAR_TOP else GLASS_SPECULAR_MID,
                clickable = true,
            )
            applySoftShadow(child, 2f)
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
        setLineSpacing(0f, 1.25f)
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
            ButtonStyle.TONAL -> Triple(SURFACE_CONTAINER_HIGH, ON_SURFACE, OUTLINE)
            ButtonStyle.OUTLINED -> Triple(Color.TRANSPARENT, ON_SURFACE, OUTLINE)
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
            if (style != ButtonStyle.OUTLINED) {
                applySoftShadow(this, if (style == ButtonStyle.FILLED) 4f else 3f)
            }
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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            background = glassCardBackground(
                context = context,
                fillColor = 0x29FFFFFF,
                radiusDp = CORNER_FULL_DP,
                strokeColor = OUTLINE_VARIANT,
                strokeWidthDp = 1f,
                specularTopColor = GLASS_SPECULAR_MID,
            )
            layoutParams = LinearLayout.LayoutParams(dp(context, 36f), dp(context, 36f)).apply {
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
                intArrayOf(PRIMARY, ON_SURFACE_MUTED),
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
            setBackgroundColor(GLASS_SCRIM)
            isClickable = true
        }
        applyEdgeToEdgePadding(backdrop, extraHorizontalDp = 24f, extraVerticalDp = 24f)

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = glassCardBackground(
                context = context,
                fillColor = GLASS_FILL_ELEVATED,
                radiusDp = CORNER_XL_DP,
                strokeColor = GLASS_BORDER_STRONG,
                strokeWidthDp = 1f,
                specularTopColor = GLASS_SPECULAR_TOP,
            )
            setPadding(dp(context, 24f), dp(context, 24f), dp(context, 24f), dp(context, 20f))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            )
        }
        applySoftShadow(card, 12f)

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
            applyWindowBlurIfSupported(window, blurBehindRadiusPx = 32)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }
        }
        dialog.show()
        return dialog
    }

    private fun buildGlassLayerDrawable(
        context: Context,
        fillColor: Int,
        radii: FloatArray,
        strokeColor: Int,
        strokeWidthDp: Float,
        specularTopColor: Int,
    ): LayerDrawable {
        val topFill = brightenSlightly(fillColor)
        val bottomFill = darkenSlightly(fillColor)
        val baseLayer = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(topFill, bottomFill),
        ).apply {
            cornerRadii = radii
        }

        val specularLayer = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(specularTopColor, GLASS_SPECULAR_MID, Color.TRANSPARENT, GLASS_SPECULAR_BOTTOM),
        ).apply {
            cornerRadii = radii
        }

        val strokePx = if (strokeWidthDp > 0f && strokeColor != Color.TRANSPARENT) {
            dp(context, strokeWidthDp).coerceAtLeast(1)
        } else {
            0
        }

        val layers = if (strokePx > 0) {
            val borderLayer = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                cornerRadii = radii
                setStroke(strokePx, strokeColor)
            }
            arrayOf<Drawable>(baseLayer, specularLayer, borderLayer)
        } else {
            arrayOf<Drawable>(baseLayer, specularLayer)
        }

        return ZeroPaddingLayerDrawable(layers).apply {
            setLayerInset(1, 1, 1, 1, 1)
        }
    }

    private fun brightenSlightly(color: Int): Int {
        val a = Color.alpha(color)
        val r = (Color.red(color) + 8).coerceAtMost(255)
        val g = (Color.green(color) + 10).coerceAtMost(255)
        val b = (Color.blue(color) + 14).coerceAtMost(255)
        return Color.argb(a, r, g, b)
    }

    private fun darkenSlightly(color: Int): Int {
        val a = Color.alpha(color)
        val r = (Color.red(color) * 0.88f).roundToInt().coerceIn(0, 255)
        val g = (Color.green(color) * 0.88f).roundToInt().coerceIn(0, 255)
        val b = (Color.blue(color) * 0.90f).roundToInt().coerceIn(0, 255)
        return Color.argb(a, r, g, b)
    }

    /**
     * Prevents LayerDrawable layer insets from overwriting explicit View padding when
     * assigned to View.background.
     */
    private class ZeroPaddingLayerDrawable(layers: Array<Drawable>) : LayerDrawable(layers) {
        override fun getPadding(padding: Rect): Boolean {
            padding.set(0, 0, 0, 0)
            return false
        }
    }

    enum class ButtonStyle {
        FILLED,
        TONAL,
        OUTLINED,
    }
}
