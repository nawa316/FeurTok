package com.feurtok.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.feurtok.app.core.UnlockTimerManager
import kotlin.math.abs

/**
 * Draggable monochrome pill showing remaining Unlock Timer allowance.
 * Tapping opens a quick control card with Pause and Skip actions.
 */
class FloatingTimerPill(
    private val context: Context,
    private val timerManager: UnlockTimerManager,
    private val onStateChanged: () -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var tickScheduled = false
    private var pillView: TextView? = null

    private val tickRunnable = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val state = timerManager.state(now)
            val view = pillView ?: return
            if (!state.isActivelyUnlocking(now)) {
                view.visibility = View.GONE
                tickScheduled = false
                onStateChanged()
                return
            }
            val remaining = state.effectiveRemainingMs(now)
            view.text = "◔ ${UnlockTimerManager.formatDuration(remaining)}"
            handler.postDelayed(this, 1000L)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun createView(): TextView {
        val view = TextView(context).apply {
            setTextColor(MonochromeTokens.ON_SURFACE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            minHeight = MonochromeTokens.dp(context, 40f)
            contentDescription = "Unlock timer"
            setPadding(
                MonochromeTokens.dp(context, 16f),
                MonochromeTokens.dp(context, 9f),
                MonochromeTokens.dp(context, 16f),
                MonochromeTokens.dp(context, 9f),
            )
            background = MonochromeTokens.glassCardBackground(
                context = context,
                fillColor = MonochromeTokens.GLASS_FLOAT,
                radiusDp = MonochromeTokens.CORNER_FULL_DP,
                strokeColor = MonochromeTokens.GLASS_BORDER_STRONG,
                strokeWidthDp = 1f,
                specularTopColor = MonochromeTokens.GLASS_SPECULAR_TOP,
            )
            MonochromeTokens.applySoftShadow(this, 10f)
            visibility = View.GONE
        }

        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL,
        ).apply {
            topMargin = MonochromeTokens.dp(context, 64f)
        }
        view.layoutParams = lp

        var downRawX = 0f
        var downRawY = 0f
        var startTransX = 0f
        var startTransY = 0f
        var moved = false
        val touchSlop = MonochromeTokens.dpF(context, 8f)

        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startTransX = v.translationX
                    startTransY = v.translationY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        moved = true
                    }
                    if (moved) {
                        v.translationX = startTransX + dx
                        v.translationY = startTransY + dy
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        openControlCard()
                    }
                    true
                }
                else -> false
            }
        }

        pillView = view
        return view
    }

    fun refresh() {
        val now = System.currentTimeMillis()
        val state = timerManager.state(now)
        val view = pillView ?: return
        handler.removeCallbacks(tickRunnable)
        if (state.isActivelyUnlocking(now)) {
            view.visibility = View.VISIBLE
            view.text = "◔ ${UnlockTimerManager.formatDuration(state.effectiveRemainingMs(now))}"
            tickScheduled = true
            handler.postDelayed(tickRunnable, 1000L)
        } else {
            view.visibility = View.GONE
            tickScheduled = false
        }
    }

    fun stop() {
        handler.removeCallbacks(tickRunnable)
        tickScheduled = false
    }

    private fun openControlCard() {
        val now = System.currentTimeMillis()
        val state = timerManager.state(now)
        val rem = UnlockTimerManager.formatDuration(state.effectiveRemainingMs(now))
        MonochromeTokens.showMonochromeCard(
            context = context,
            title = "Unlock session ($rem left)",
            body = "Pause re-blocks your surfaces and saves the remaining time. Skip ends the session and forfeits what is left until the next refill.",
            primaryLabel = "Pause",
            secondaryLabel = "Skip",
            onPrimary = {
                timerManager.pauseSession(System.currentTimeMillis())
                refresh()
                onStateChanged()
            },
            onSecondary = {
                timerManager.skipSession(System.currentTimeMillis())
                refresh()
                onStateChanged()
            },
        )
    }
}
