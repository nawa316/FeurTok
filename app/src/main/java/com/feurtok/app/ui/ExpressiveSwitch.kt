package com.feurtok.app.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import android.widget.Switch

/**
 * Custom Apple Liquid Glass + Material 3 Expressive monochrome switch drawn purely in code.
 * 52x32dp translucent frosted glass track with luminous hairline border and top specular
 * highlight; handle expands from 16dp to 24dp when checked and draws a crisp check mark.
 */
class ExpressiveSwitch(context: Context) : View(context) {

    private var checked: Boolean = false
    private var progress: Float = 0f
    private var animator: ValueAnimator? = null

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val specularPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = MonochromeTokens.dpF(context, 1f)
        color = MonochromeTokens.GLASS_SPECULAR_TOP
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = MonochromeTokens.dpF(context, 1.5f)
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = MonochromeTokens.dpF(context, 2.2f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = MonochromeTokens.PRIMARY
    }

    private val trackRect = RectF()
    private val specularRect = RectF()
    private val checkPath = Path()

    private val viewW = MonochromeTokens.dp(context, 56f)
    private val viewH = MonochromeTokens.dp(context, 40f)
    private val trackW = MonochromeTokens.dpF(context, 52f)
    private val trackH = MonochromeTokens.dpF(context, 32f)
    private val uncheckedRadius = MonochromeTokens.dpF(context, 8f)
    private val checkedRadius = MonochromeTokens.dpF(context, 12f)
    private val specularInset = MonochromeTokens.dpF(context, 1.5f)

    var isChecked: Boolean
        get() = checked
        set(value) = setChecked(value, animate = false)

    fun setChecked(value: Boolean, animate: Boolean) {
        if (checked == value && (!animate || animator == null)) {
            progress = if (value) 1f else 0f
            invalidate()
            return
        }
        checked = value
        animator?.cancel()
        val target = if (value) 1f else 0f
        if (!animate) {
            progress = target
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(progress, target).apply {
            duration = 180L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(viewW, viewH)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val left = cx - trackW / 2f
        val top = cy - trackH / 2f
        val right = cx + trackW / 2f
        val bottom = cy + trackH / 2f
        val corner = trackH / 2f

        trackRect.set(left, top, right, bottom)
        trackPaint.color = blendColor(
            MonochromeTokens.SURFACE_CONTAINER_HIGH,
            MonochromeTokens.PRIMARY,
            progress,
        )
        canvas.drawRoundRect(trackRect, corner, corner, trackPaint)

        if (progress < 1f) {
            val uncheckedFade = (1f - progress).coerceIn(0f, 1f)

            // Subtle inner top specular reflection on the frosted glass track
            specularRect.set(
                left + specularInset,
                top + specularInset,
                right - specularInset,
                bottom - specularInset,
            )
            specularPaint.alpha = (0x38 * uncheckedFade).toInt()
            canvas.drawRoundRect(specularRect, corner - specularInset, corner - specularInset, specularPaint)

            // Luminous glass hairline border
            borderPaint.color = MonochromeTokens.GLASS_BORDER_STRONG
            borderPaint.alpha = (0x6B * uncheckedFade).toInt()
            val inset = borderPaint.strokeWidth / 2f
            trackRect.inset(inset, inset)
            canvas.drawRoundRect(trackRect, corner, corner, borderPaint)
        }

        val radius = uncheckedRadius + (checkedRadius - uncheckedRadius) * progress
        val pad = trackH / 2f
        val isRtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val startX = if (isRtl) right - pad else left + pad
        val endX = if (isRtl) left + pad else right - pad
        val thumbX = startX + (endX - startX) * progress

        thumbPaint.color = blendColor(
            MonochromeTokens.ON_SURFACE_VARIANT,
            MonochromeTokens.ON_PRIMARY,
            progress,
        )
        canvas.drawCircle(thumbX, cy, radius, thumbPaint)

        if (progress > 0.35f) {
            val checkAlpha = (((progress - 0.35f) / 0.65f).coerceIn(0f, 1f) * 255).toInt()
            checkPaint.alpha = checkAlpha
            val s = radius * 0.45f
            checkPath.reset()
            checkPath.moveTo(thumbX - s * 0.9f, cy + s * 0.05f)
            checkPath.lineTo(thumbX - s * 0.2f, cy + s * 0.75f)
            checkPath.lineTo(thumbX + s * 1.0f, cy - s * 0.65f)
            canvas.drawPath(checkPath, checkPaint)
        }
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Switch::class.java.name
        info.isCheckable = true
        info.isChecked = checked
    }

    private fun blendColor(from: Int, to: Int, t: Float): Int {
        val clamped = t.coerceIn(0f, 1f)
        val a = ((from ushr 24) + ((to ushr 24) - (from ushr 24)) * clamped).toInt()
        val r = (((from ushr 16) and 0xFF) + (((to ushr 16) and 0xFF) - ((from ushr 16) and 0xFF)) * clamped).toInt()
        val g = (((from ushr 8) and 0xFF) + (((to ushr 8) and 0xFF) - ((from ushr 8) and 0xFF)) * clamped).toInt()
        val b = ((from and 0xFF) + ((to and 0xFF) - (from and 0xFF)) * clamped).toInt()
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }
}
