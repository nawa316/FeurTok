package com.feurtok.app.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.feurtok.app.BuildConfig
import com.feurtok.app.core.FeedLayout
import com.feurtok.app.core.FeurConfig
import com.feurtok.app.core.NavTab
import com.feurtok.app.core.RefillPeriod
import com.feurtok.app.core.Surface
import com.feurtok.app.core.UnlockTimerManager
import com.feurtok.app.core.VideoLinkBehavior

/**
 * Full-screen Material 3 Expressive monochrome settings dialog for FeurTok.
 * Mirrors FeurTube's overview + subpage navigation, adds YouTube-style FYP &
 * Pagination controls, live nav-bar preview, Unlock Timer, and Permanent Lock.
 */
class SettingsDialog(
    private val context: Context,
    private val config: FeurConfig,
    private val timerManager: UnlockTimerManager,
    private val onApplyChanges: () -> Unit,
    private val onCheckUpdatesNow: () -> Unit,
) {
    private enum class Section {
        OVERVIEW,
        FYP_PAGINATION,
        BLOCKED_SURFACES,
        UNLOCK_TIMER,
        NAVIGATION_BAR,
        LANDING_PAGE,
        DISPLAY_PLAYBACK,
        PRIVACY_UPDATES,
    }

    private var currentSection = Section.OVERVIEW
    private var dirty = false
    private lateinit var dialog: Dialog
    private lateinit var headerContainer: LinearLayout
    private lateinit var bodyContainer: LinearLayout
    private lateinit var footerContainer: LinearLayout

    fun show() {
        dialog = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = MonochromeTokens.ambientCanvasBackground(context)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        MonochromeTokens.applyEdgeToEdgePadding(root, extraHorizontalDp = 16f, extraVerticalDp = 12f)

        headerContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                MonochromeTokens.dp(context, 4f),
                MonochromeTokens.dp(context, 8f),
                MonochromeTokens.dp(context, 4f),
                MonochromeTokens.dp(context, 12f),
            )
        }

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }
        bodyContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, MonochromeTokens.dp(context, 16f))
        }
        scroll.addView(bodyContainer)

        footerContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, MonochromeTokens.dp(context, 12f), 0, MonochromeTokens.dp(context, 4f))
        }

        root.addView(headerContainer)
        root.addView(scroll)
        root.addView(footerContainer)

        dialog.setContentView(root)
        dialog.window?.let { window ->
            MonochromeTokens.styleFullscreenWindow(window)
            MonochromeTokens.applyWindowBlurIfSupported(window, blurBehindRadiusPx = 24)
        }
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                if (currentSection != Section.OVERVIEW) {
                    navigateTo(Section.OVERVIEW)
                } else {
                    closeAndApplyIfDirty()
                }
                true
            } else {
                false
            }
        }

        render()
        dialog.show()
    }

    private fun navigateTo(section: Section) {
        currentSection = section
        render()
    }

    private fun closeAndApplyIfDirty() {
        if (dirty) {
            config.commitSettingsSession()
            dialog.dismiss()
            onApplyChanges()
        } else {
            dialog.dismiss()
        }
    }

    private fun render() {
        headerContainer.removeAllViews()
        bodyContainer.removeAllViews()
        footerContainer.removeAllViews()

        if (currentSection != Section.OVERVIEW) {
            val backRow = TextView(context).apply {
                text = "← Back"
                setTextColor(MonochromeTokens.ON_SURFACE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER_VERTICAL
                minHeight = MonochromeTokens.dp(context, 38f)
                setPadding(
                    MonochromeTokens.dp(context, 14f),
                    MonochromeTokens.dp(context, 8f),
                    MonochromeTokens.dp(context, 16f),
                    MonochromeTokens.dp(context, 8f),
                )
                background = MonochromeTokens.glassSurface(
                    context = context,
                    fillColor = MonochromeTokens.SURFACE_CONTAINER,
                    topRadiusDp = MonochromeTokens.CORNER_FULL_DP,
                    bottomRadiusDp = MonochromeTokens.CORNER_FULL_DP,
                    strokeColor = MonochromeTokens.OUTLINE_VARIANT,
                    strokeWidthDp = 1f,
                )
                MonochromeTokens.applySoftShadow(this, 3f)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    bottomMargin = MonochromeTokens.dp(context, 10f)
                }
                setOnClickListener { navigateTo(Section.OVERVIEW) }
            }
            headerContainer.addView(backRow)
        }

        val title = when (currentSection) {
            Section.OVERVIEW -> "FeurTok"
            Section.FYP_PAGINATION -> "FYP & pagination"
            Section.BLOCKED_SURFACES -> "Blocked surfaces"
            Section.UNLOCK_TIMER -> "Unlock timer"
            Section.NAVIGATION_BAR -> "Navigation bar"
            Section.LANDING_PAGE -> "Landing page"
            Section.DISPLAY_PLAYBACK -> "Display and playback"
            Section.PRIVACY_UPDATES -> "Privacy and updates"
        }
        headerContainer.addView(MonochromeTokens.makeHeadline(context, title))

        when (currentSection) {
            Section.OVERVIEW -> renderOverview()
            Section.FYP_PAGINATION -> renderFypPagination()
            Section.BLOCKED_SURFACES -> renderBlockedSurfaces()
            Section.UNLOCK_TIMER -> renderUnlockTimer()
            Section.NAVIGATION_BAR -> renderNavigationBar()
            Section.LANDING_PAGE -> renderLandingPage()
            Section.DISPLAY_PLAYBACK -> renderDisplayPlayback()
            Section.PRIVACY_UPDATES -> renderPrivacyUpdates()
        }

        renderFooter()
    }

    private fun renderOverview() {
        val snap = config.snapshot()
        val timer = timerManager.state()

        if (snap.permanentLock) {
            val lockBanner = MonochromeTokens.makeBody(
                context,
                "Permanent lock is active. Frozen blocks cannot be turned off without reinstalling.",
            ).apply {
                background = MonochromeTokens.glassCardBackground(
                    context = context,
                    fillColor = MonochromeTokens.SURFACE_CONTAINER_HIGH,
                    radiusDp = MonochromeTokens.CORNER_M_DP,
                    strokeColor = MonochromeTokens.OUTLINE,
                    strokeWidthDp = 1f,
                )
                setPadding(
                    MonochromeTokens.dp(context, 16f),
                    MonochromeTokens.dp(context, 12f),
                    MonochromeTokens.dp(context, 16f),
                    MonochromeTokens.dp(context, 12f),
                )
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    bottomMargin = MonochromeTokens.dp(context, 8f)
                }
            }
            MonochromeTokens.applySoftShadow(lockBanner, 4f)
            bodyContainer.addView(lockBanner)
        }

        bodyContainer.addView(MonochromeTokens.makeSectionLabel(context, "Intentional FYP"))
        val fypGroup = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val layoutShort = if (snap.feedLayout == FeedLayout.GRID_2COL) "Thumbnail grid" else "Single column"
        fypGroup.addView(
            MonochromeTokens.makeNavRow(
                context = context,
                title = "FYP & pagination",
                summary = "$layoutShort · ${snap.pageBatchSize} videos/page",
                leadingGlyph = "⊞",
            ) { navigateTo(Section.FYP_PAGINATION) }
        )
        fypGroup.addView(
            MonochromeTokens.makeNavRow(
                context = context,
                title = "Blocked surfaces",
                summary = "${snap.blockedSurfaces.size} of ${Surface.entries.size} blocked",
                leadingGlyph = "⊘",
            ) { navigateTo(Section.BLOCKED_SURFACES) }
        )
        val timerSummary = when {
            !timer.enabled -> "Off"
            timer.sessionRunning -> "Active · ${UnlockTimerManager.formatDuration(timer.effectiveRemainingMs(System.currentTimeMillis()))} left"
            else -> "${timer.period.label} · ${timer.allowanceMinutes}m allowance"
        }
        fypGroup.addView(
            MonochromeTokens.makeNavRow(
                context = context,
                title = "Unlock timer",
                summary = timerSummary,
                leadingGlyph = "◔",
            ) { navigateTo(Section.UNLOCK_TIMER) }
        )
        MonochromeTokens.sealGroup(context, fypGroup)
        bodyContainer.addView(fypGroup)

        bodyContainer.addView(MonochromeTokens.makeSectionLabel(context, "Navigation"))
        val navGroup = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        navGroup.addView(
            MonochromeTokens.makeNavRow(
                context = context,
                title = "Navigation bar",
                summary = "${snap.visibleTabs().size} of ${NavTab.entries.size} visible",
                leadingGlyph = "▤",
            ) { navigateTo(Section.NAVIGATION_BAR) }
        )
        navGroup.addView(
            MonochromeTokens.makeNavRow(
                context = context,
                title = "Landing page",
                summary = snap.effectiveLandingTab().label,
                leadingGlyph = "→",
            ) { navigateTo(Section.LANDING_PAGE) }
        )
        MonochromeTokens.sealGroup(context, navGroup)
        bodyContainer.addView(navGroup)

        bodyContainer.addView(MonochromeTokens.makeSectionLabel(context, "Experience"))
        val expGroup = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val displaySummary = buildList {
            if (snap.forcePureDark) add("Pure dark")
            if (snap.grayscale) add("Grayscale")
            if (snap.backgroundPlayback) add("Background audio")
        }.ifEmpty { listOf("Default") }.joinToString(" · ")
        expGroup.addView(
            MonochromeTokens.makeNavRow(
                context = context,
                title = "Display and playback",
                summary = displaySummary,
                leadingGlyph = "◐",
            ) { navigateTo(Section.DISPLAY_PLAYBACK) }
        )
        val privacySummary = if (snap.blockTelemetry) "Telemetry blocked" else "Telemetry allowed"
        expGroup.addView(
            MonochromeTokens.makeNavRow(
                context = context,
                title = "Privacy and updates",
                summary = "$privacySummary · v${BuildConfig.VERSION_NAME}",
                leadingGlyph = "◇",
            ) { navigateTo(Section.PRIVACY_UPDATES) }
        )
        MonochromeTokens.sealGroup(context, expGroup)
        bodyContainer.addView(expGroup)
    }

    private fun renderFypPagination() {
        val snap = config.snapshot()

        bodyContainer.addView(MonochromeTokens.makeSectionLabel(context, "YouTube-style FYP layout"))
        val layoutGroup = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        for (layout in FeedLayout.entries) {
            layoutGroup.addView(
                MonochromeTokens.makeRadioRow(
                    context = context,
                    title = layout.label,
                    summary = layout.description,
                    selected = snap.feedLayout == layout,
                ) {
                    config.setFeedLayout(layout)
                    dirty = true
                    render()
                }
            )
        }
        MonochromeTokens.sealGroup(context, layoutGroup)
        bodyContainer.addView(layoutGroup)

        bodyContainer.addView(MonochromeTokens.makeSectionLabel(context, "Videos per page (pagination batch)"))
        val batchGroup = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        for (size in FeurConfig.BATCH_SIZE_PRESETS) {
            batchGroup.addView(
                MonochromeTokens.makeRadioRow(
                    context = context,
                    title = "$size videos per page",
                    summary = "Stops after $size thumbnails until you tap 'Muat Berikutnya'",
                    selected = snap.pageBatchSize == size,
                ) {
                    config.setPageBatchSize(size)
                    dirty = true
                    render()
                }
            )
        }
        MonochromeTokens.sealGroup(context, batchGroup)
        bodyContainer.addView(batchGroup)

        bodyContainer.addView(MonochromeTokens.makeSectionLabel(context, "Shared TikTok video links"))
        val linkGroup = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        for (behavior in VideoLinkBehavior.entries) {
            linkGroup.addView(
                MonochromeTokens.makeRadioRow(
                    context = context,
                    title = behavior.label,
                    summary = behavior.description,
                    selected = snap.videoLinkBehavior == behavior,
                ) {
                    config.setVideoLinkBehavior(behavior)
                    dirty = true
                    render()
                }
            )
        }
        MonochromeTokens.sealGroup(context, linkGroup)
        bodyContainer.addView(linkGroup)
    }

    private fun renderBlockedSurfaces() {
        val snap = config.snapshot()
        bodyContainer.addView(MonochromeTokens.makeSectionLabel(context, "Surfaces & anti-doomscroll"))
        val group = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        for (surface in Surface.entries) {
            val frozen = snap.isSurfaceFrozen(surface)
            val description = if (frozen) {
                "${surface.description} (frozen by Permanent lock)"
            } else {
                surface.description
            }
            group.addView(
                MonochromeTokens.makeSwitchRow(
                    context = context,
                    title = surface.title,
                    summary = description,
                    initialChecked = surface in snap.blockedSurfaces,
                    enabled = !frozen,
                ) { checked ->
                    val ok = config.setBlocked(surface, checked)
                    if (ok) dirty = true
                    ok
                }
            )
        }
        MonochromeTokens.sealGroup(context, group)
        bodyContainer.addView(group)
    }

    private fun renderUnlockTimer() {
        val snap = config.snapshot()
        val now = System.currentTimeMillis()
        val timer = timerManager.state(now)

        bodyContainer.addView(MonochromeTokens.makeSectionLabel(context, "Allowance"))
        val enableGroup = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val canToggleEnable = !(snap.permanentLock && !timer.enabled)
        enableGroup.addView(
            MonochromeTokens.makeSwitchRow(
                context = context,
                title = "Enable unlock timer",
                summary = "Temporarily allow chosen blocked surfaces within a bounded allowance",
                initialChecked = timer.enabled,
                enabled = canToggleEnable,
            ) { checked ->
                val ok = timerManager.setEnabled(checked, snap.permanentLock, now)
                if (ok) {
                    dirty = true
                    render()
                }
                ok
            }
        )
        MonochromeTokens.sealGroup(context, enableGroup)
        bodyContainer.addView(enableGroup)

        if (!timer.enabled) return

        bodyContainer.addView(MonochromeTokens.makeSectionLabel(context, "Current session"))
        val remMs = timer.effectiveRemainingMs(now)
        val statusCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = MonochromeTokens.glassCardBackground(
                context = context,
                fillColor = MonochromeTokens.GLASS_FILL_ELEVATED,
                radiusDp = MonochromeTokens.CORNER_L_DP,
                strokeColor = MonochromeTokens.OUTLINE,
                strokeWidthDp = 1f,
            )
            setPadding(
                MonochromeTokens.dp(context, 20f),
                MonochromeTokens.dp(context, 18f),
                MonochromeTokens.dp(context, 20f),
                MonochromeTokens.dp(context, 18f),
            )
        }
        MonochromeTokens.applySoftShadow(statusCard, 6f)
        statusCard.addView(
            MonochromeTokens.makeTitleLarge(context, "${UnlockTimerManager.formatDuration(remMs)} remaining")
        )
        val stateLabel = when {
            timer.unlockedSurfaces.isEmpty() -> "Pick at least one blocked surface below to start a session."
            timer.sessionRunning -> "Session is running. Selected surfaces are temporarily unlocked."
            remMs <= 0L -> "Allowance used up until the next ${timer.period.label.lowercase()} refill."
            else -> "Session paused. Blocked surfaces remain hidden."
        }
        statusCard.addView(MonochromeTokens.makeBody(context, stateLabel).apply {
            setPadding(0, MonochromeTokens.dp(context, 6f), 0, MonochromeTokens.dp(context, 14f))
        })

        val btnRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val gap = MonochromeTokens.dp(context, 8f)
        if (timer.sessionRunning) {
            btnRow.addView(
                MonochromeTokens.makePillButton(context, "Pause", MonochromeTokens.ButtonStyle.FILLED) {
                    timerManager.pauseSession(System.currentTimeMillis())
                    dirty = true
                    render()
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = gap },
            )
            btnRow.addView(
                MonochromeTokens.makePillButton(context, "Skip", MonochromeTokens.ButtonStyle.OUTLINED) {
                    timerManager.skipSession(System.currentTimeMillis())
                    dirty = true
                    render()
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
        } else {
            val startBtn = MonochromeTokens.makePillButton(
                context,
                if (remMs < timer.allowanceMinutes * 60_000L && remMs > 0L) "Resume session" else "Start session",
                MonochromeTokens.ButtonStyle.FILLED,
            ) {
                if (timerManager.startOrResumeSession(System.currentTimeMillis())) {
                    dirty = true
                    render()
                }
            }
            if (remMs <= 0L || timer.unlockedSurfaces.isEmpty()) {
                startBtn.alpha = 0.38f
                startBtn.isEnabled = false
            }
            btnRow.addView(startBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        statusCard.addView(btnRow)
        bodyContainer.addView(statusCard)

        bodyContainer.addView(MonochromeTokens.makeSectionLabel(context, "Refill schedule"))
        val periodGroup = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        for (period in RefillPeriod.entries) {
            val disabledByLock = snap.permanentLock && timer.period == RefillPeriod.WEEKLY && period == RefillPeriod.DAILY
            periodGroup.addView(
                MonochromeTokens.makeRadioRow(
                    context = context,
                    title = period.label,
                    summary = period.description,
                    selected = timer.period == period,
                    enabled = !disabledByLock,
                ) {
                    if (timerManager.setPeriod(period, snap.permanentLock, System.currentTimeMillis())) {
                        dirty = true
                        render()
                    }
                }
            )
        }
        MonochromeTokens.sealGroup(context, periodGroup)
        bodyContainer.addView(periodGroup)

        bodyContainer.addView(MonochromeTokens.makeSectionLabel(context, "Duration"))
        val durGroup = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        for (minutes in UnlockTimerManager.PRESET_MINUTES) {
            val label = if (minutes >= 60) "${minutes / 60}h" else "${minutes}m"
            val disabledByLock = snap.permanentLock && minutes > timer.allowanceMinutes
            durGroup.addView(
                MonochromeTokens.makeRadioRow(
                    context = context,
                    title = label,
                    summary = if (disabledByLock) "Locked (can only shorten under Permanent lock)" else "",
                    selected = timer.allowanceMinutes == minutes,
                    enabled = !disabledByLock,
                ) {
                    if (timerManager.setAllowanceMinutes(minutes, snap.permanentLock, System.currentTimeMillis())) {
                        dirty = true
                        render()
                    }
                }
            )
        }
        MonochromeTokens.sealGroup(context, durGroup)
        bodyContainer.addView(durGroup)

        bodyContainer.addView(MonochromeTokens.makeSectionLabel(context, "Surfaces unlocked during session"))
        val surfGroup = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        for (surface in Surface.entries) {
            val isCurrentlyBlocked = surface in snap.blockedSurfaces
            val inTimer = surface in timer.unlockedSurfaces
            val disabledByLock = snap.permanentLock && !inTimer
            val enabled = isCurrentlyBlocked && !disabledByLock
            surfGroup.addView(
                MonochromeTokens.makeSwitchRow(
                    context = context,
                    title = surface.title,
                    summary = if (!isCurrentlyBlocked) "Not blocked" else surface.description,
                    initialChecked = inTimer,
                    enabled = enabled,
                ) { checked ->
                    val ok = timerManager.toggleSurface(surface, checked, snap.permanentLock, System.currentTimeMillis())
                    if (ok) dirty = true
                    ok
                }
            )
        }
        MonochromeTokens.sealGroup(context, surfGroup)
        bodyContainer.addView(surfGroup)
    }

    private fun renderNavigationBar() {
        val snap = config.snapshot()

        bodyContainer.addView(MonochromeTokens.makeSectionLabel(context, "Preview"))
        val previewBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = MonochromeTokens.glassCardBackground(
                context = context,
                fillColor = MonochromeTokens.GLASS_CHROME,
                radiusDp = MonochromeTokens.CORNER_XL_DP,
                strokeColor = MonochromeTokens.OUTLINE,
                strokeWidthDp = 1f,
            )
            setPadding(
                MonochromeTokens.dp(context, 10f),
                MonochromeTokens.dp(context, 10f),
                MonochromeTokens.dp(context, 10f),
                MonochromeTokens.dp(context, 10f),
            )
        }
        MonochromeTokens.applySoftShadow(previewBar, 6f)
        for (tab in snap.visibleTabs()) {
            val isLanding = tab == snap.effectiveLandingTab()
            previewBar.addView(
                TextView(context).apply {
                    text = tab.label
                    setTextColor(
                        if (isLanding) MonochromeTokens.ON_PRIMARY
                        else MonochromeTokens.ON_SURFACE_VARIANT
                    )
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    gravity = Gravity.CENTER
                    setPadding(
                        MonochromeTokens.dp(context, 8f),
                        MonochromeTokens.dp(context, 8f),
                        MonochromeTokens.dp(context, 8f),
                        MonochromeTokens.dp(context, 8f),
                    )
                    if (isLanding) {
                        background = MonochromeTokens.roundedSurface(
                            context = context,
                            fillColor = MonochromeTokens.PRIMARY,
                            topRadiusDp = MonochromeTokens.CORNER_FULL_DP,
                            bottomRadiusDp = MonochromeTokens.CORNER_FULL_DP,
                        )
                    }
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
        }
        bodyContainer.addView(previewBar)

        bodyContainer.addView(MonochromeTokens.makeSectionLabel(context, "Visible tabs"))
        val group = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val visibleCount = snap.visibleTabs().size
        for (tab in NavTab.entries) {
            val isVisible = tab !in snap.hiddenTabs
            val isLastVisible = isVisible && visibleCount == 1
            group.addView(
                MonochromeTokens.makeSwitchRow(
                    context = context,
                    title = tab.label,
                    summary = if (isLastVisible) "At least one tab must stay visible" else "Show ${tab.label} in the bottom bar",
                    initialChecked = isVisible,
                    enabled = !isLastVisible,
                ) { checked ->
                    val ok = config.setTabHidden(tab, !checked)
                    if (ok) {
                        dirty = true
                        render()
                    }
                    ok
                }
            )
        }
        MonochromeTokens.sealGroup(context, group)
        bodyContainer.addView(group)
    }

    private fun renderLandingPage() {
        val snap = config.snapshot()
        bodyContainer.addView(MonochromeTokens.makeSectionLabel(context, "Open FeurTok on"))
        val group = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        for (tab in NavTab.entries) {
            val hidden = tab in snap.hiddenTabs
            group.addView(
                MonochromeTokens.makeRadioRow(
                    context = context,
                    title = tab.label,
                    summary = if (hidden) "Tab is hidden in Navigation bar" else tab.url.removePrefix("https://"),
                    selected = snap.effectiveLandingTab() == tab,
                    enabled = !hidden,
                ) {
                    if (config.setLandingTab(tab)) {
                        dirty = true
                        render()
                    }
                }
            )
        }
        MonochromeTokens.sealGroup(context, group)
        bodyContainer.addView(group)
    }

    private fun renderDisplayPlayback() {
        val snap = config.snapshot()
        bodyContainer.addView(MonochromeTokens.makeSectionLabel(context, "Display"))
        val displayGroup = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        displayGroup.addView(
            MonochromeTokens.makeSwitchRow(
                context = context,
                title = "Grayscale",
                summary = "Render FeurTok thumbnails, videos, and UI without colour",
                initialChecked = snap.grayscale,
            ) { checked ->
                config.setGrayscale(checked)
                dirty = true
                true
            }
        )
        displayGroup.addView(
            MonochromeTokens.makeSwitchRow(
                context = context,
                title = "Force pure dark",
                summary = "Override TikTok surfaces with deep #080A0F obsidian dark backgrounds",
                initialChecked = snap.forcePureDark,
            ) { checked ->
                config.setForcePureDark(checked)
                dirty = true
                true
            }
        )
        MonochromeTokens.sealGroup(context, displayGroup)
        bodyContainer.addView(displayGroup)

        bodyContainer.addView(MonochromeTokens.makeSectionLabel(context, "Playback"))
        val playbackGroup = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        playbackGroup.addView(
            MonochromeTokens.makeSwitchRow(
                context = context,
                title = "Background playback",
                summary = "Keep audio playing when switching apps or locking the screen",
                initialChecked = snap.backgroundPlayback,
            ) { checked ->
                config.setBackgroundPlayback(checked)
                dirty = true
                true
            }
        )
        MonochromeTokens.sealGroup(context, playbackGroup)
        bodyContainer.addView(playbackGroup)
    }

    private fun renderPrivacyUpdates() {
        val snap = config.snapshot()
        bodyContainer.addView(MonochromeTokens.makeSectionLabel(context, "Privacy"))
        val privGroup = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        privGroup.addView(
            MonochromeTokens.makeSwitchRow(
                context = context,
                title = "Block telemetry",
                summary = "Cancel TikTok analytics and tracking log uploads (stays reversible under Permanent lock)",
                initialChecked = snap.blockTelemetry,
            ) { checked ->
                config.setBlockTelemetry(checked)
                dirty = true
                true
            }
        )
        MonochromeTokens.sealGroup(context, privGroup)
        bodyContainer.addView(privGroup)

        bodyContainer.addView(MonochromeTokens.makeSectionLabel(context, "Updates"))
        val updGroup = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        updGroup.addView(
            MonochromeTokens.makeSwitchRow(
                context = context,
                title = "Automatic update check",
                summary = "Check GitHub Releases on launch for newer FeurTok builds",
                initialChecked = snap.autoUpdateCheck,
            ) { checked ->
                config.setAutoUpdateCheck(checked)
                dirty = true
                true
            }
        )
        updGroup.addView(
            MonochromeTokens.makeNavRow(
                context = context,
                title = "Check for updates now",
                summary = "Installed version ${BuildConfig.VERSION_NAME}",
                leadingGlyph = "↻",
            ) { onCheckUpdatesNow() }
        )
        MonochromeTokens.sealGroup(context, updGroup)
        bodyContainer.addView(updGroup)
    }

    private fun renderFooter() {
        val snap = config.snapshot()
        val gap = MonochromeTokens.dp(context, 8f)

        if (!snap.permanentLock) {
            val lockBtn = MonochromeTokens.makePillButton(
                context,
                "Permanent lock",
                MonochromeTokens.ButtonStyle.TONAL,
            ) {
                MonochromeTokens.showMonochromeCard(
                    context = context,
                    title = "Enable permanent lock?",
                    body = "Your currently blocked surfaces will be frozen for this installation. You can still turn additional blocks on later, but frozen blocks cannot be turned off without reinstalling FeurTok.",
                    primaryLabel = "Enable lock",
                    secondaryLabel = "Cancel",
                    onPrimary = {
                        config.enablePermanentLock()
                        dirty = true
                        render()
                    },
                )
            }
            footerContainer.addView(
                lockBtn,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = gap
                },
            )
        }

        val doneBtn = MonochromeTokens.makePillButton(
            context,
            "Done",
            MonochromeTokens.ButtonStyle.FILLED,
        ) {
            closeAndApplyIfDirty()
        }
        footerContainer.addView(
            doneBtn,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
    }
}
