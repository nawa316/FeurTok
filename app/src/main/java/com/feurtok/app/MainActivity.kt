package com.feurtok.app

import android.annotation.SuppressLint
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.feurtok.app.core.FeurConfig
import com.feurtok.app.core.NavTab
import com.feurtok.app.core.NavigationDecision
import com.feurtok.app.core.RequestFilter
import com.feurtok.app.core.SharedPreferencesStore
import com.feurtok.app.core.Surface
import com.feurtok.app.core.TikTokScriptBuilder
import com.feurtok.app.core.UnlockTimerManager
import com.feurtok.app.ui.FloatingTimerPill
import com.feurtok.app.ui.MonochromeTokens
import com.feurtok.app.ui.SettingsDialog
import com.feurtok.app.update.UpdateChecker
import com.feurtok.app.web.FeurTokJsBridge
import com.feurtok.app.web.FeurWebView
import java.io.ByteArrayInputStream

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var config: FeurConfig
    private lateinit var timerManager: UnlockTimerManager

    private lateinit var rootContainer: FrameLayout
    private lateinit var chromeContainer: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var searchBarContainer: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var settingsButton: TextView
    private lateinit var contentFrame: FrameLayout
    private lateinit var webView: FeurWebView
    private lateinit var blockedOverlay: LinearLayout
    private lateinit var blockedTitle: TextView
    private lateinit var blockedMessage: TextView
    private lateinit var searchEmptyOverlay: LinearLayout
    private lateinit var profileOverlay: LinearLayout
    private lateinit var profileOverlaySubtitle: TextView
    private lateinit var bottomNavBar: LinearLayout
    private lateinit var fullscreenContainer: FrameLayout
    private lateinit var floatingTimerPill: FloatingTimerPill

    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var activeTab: NavTab = NavTab.FYP
    private var hasUpdateAvailable: Boolean = false
    private var isWatchModeOpen: Boolean = false
    private var documentStartHookHandler: ScriptHandler? = null
    private var loggedInUsername: String? = null
    private var lastHandledWebUrl: String? = null
    private var lastVerificationCompletedAtMs: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = getSharedPreferences(FeurConfig.PREFS_NAME, MODE_PRIVATE)
        val store = SharedPreferencesStore(prefs)
        config = FeurConfig(store)
        timerManager = UnlockTimerManager(store)
        loggedInUsername = prefs.getString(KEY_LAST_PROFILE_USER, null)?.takeIf { it.isNotBlank() }

        setupWindow()
        buildUi()
        configureWebView()
        registerBackNavigation()

        applyDisplayAndNavConfig()
        floatingTimerPill.refresh()

        val initialTab = config.snapshot().effectiveLandingTab()
        activeTab = initialTab
        rebuildBottomNavBar()
        val intentUrl = extractInitialUrl(intent)
        if (intentUrl != null) {
            navigateToUrl(intentUrl)
        } else {
            navigateToTab(initialTab)
        }

        if (!config.hasSeenOnboarding()) {
            showOnboardingCard()
        } else if (config.snapshot().autoUpdateCheck) {
            UpdateChecker.check(this, manual = false) {
                hasUpdateAvailable = true
                updateSettingsBadge()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val url = extractInitialUrl(intent) ?: return
        navigateToUrl(url)
    }

    override fun onResume() {
        super.onResume()
        floatingTimerPill.refresh()
        webView.onResume()
    }

    override fun onPause() {
        super.onPause()
        flushWebViewCookies()
        if (!config.snapshot().backgroundPlayback) {
            webView.onPause()
        }
    }

    override fun onDestroy() {
        documentStartHookHandler?.remove()
        documentStartHookHandler = null
        floatingTimerPill.stop()
        webView.destroy()
        super.onDestroy()
    }

    private fun setupWindow() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
    }

    private fun buildUi() {
        rootContainer = FrameLayout(this).apply {
            setBackgroundColor(MonochromeTokens.SURFACE)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        chromeContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        // Top bar (Pure Monochrome Dark chrome)
        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(MonochromeTokens.SURFACE)
            setPadding(
                MonochromeTokens.dp(this@MainActivity, 16f),
                MonochromeTokens.dp(this@MainActivity, 8f),
                MonochromeTokens.dp(this@MainActivity, 12f),
                MonochromeTokens.dp(this@MainActivity, 8f),
            )
        }

        val brand = TextView(this).apply {
            text = "◇ FeurTok"
            setTextColor(MonochromeTokens.ON_SURFACE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = -0.01f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                val target = config.snapshot().effectiveLandingTab()
                navigateToTab(target)
            }
        }

        val searchBtn = TextView(this).apply {
            text = "Search"
            setTextColor(MonochromeTokens.ON_SURFACE_VARIANT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            minHeight = MonochromeTokens.dp(this@MainActivity, 38f)
            setPadding(
                MonochromeTokens.dp(this@MainActivity, 14f),
                MonochromeTokens.dp(this@MainActivity, 8f),
                MonochromeTokens.dp(this@MainActivity, 14f),
                MonochromeTokens.dp(this@MainActivity, 8f),
            )
            background = MonochromeTokens.roundedSurface(
                context = this@MainActivity,
                fillColor = MonochromeTokens.SURFACE_CONTAINER,
                topRadiusDp = MonochromeTokens.CORNER_FULL_DP,
                bottomRadiusDp = MonochromeTokens.CORNER_FULL_DP,
                strokeColor = MonochromeTokens.OUTLINE_VARIANT,
                strokeWidthDp = 1f,
            )
            setOnClickListener { openSearchTab(focusInput = true) }
        }

        settingsButton = TextView(this).apply {
            text = "Settings"
            setTextColor(MonochromeTokens.ON_SURFACE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            minHeight = MonochromeTokens.dp(this@MainActivity, 38f)
            setPadding(
                MonochromeTokens.dp(this@MainActivity, 14f),
                MonochromeTokens.dp(this@MainActivity, 8f),
                MonochromeTokens.dp(this@MainActivity, 14f),
                MonochromeTokens.dp(this@MainActivity, 8f),
            )
            background = MonochromeTokens.roundedSurface(
                context = this@MainActivity,
                fillColor = MonochromeTokens.SURFACE_CONTAINER_HIGH,
                topRadiusDp = MonochromeTokens.CORNER_FULL_DP,
                bottomRadiusDp = MonochromeTokens.CORNER_FULL_DP,
                strokeColor = MonochromeTokens.OUTLINE,
                strokeWidthDp = 1f,
            )
            setOnClickListener { openSettings() }
        }

        topBar.addView(brand)
        topBar.addView(
            searchBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = MonochromeTokens.dp(this@MainActivity, 8f) },
        )
        topBar.addView(settingsButton)

        // Native monochrome Search bar (shown on Search tab so search works 100% reliably)
        searchBarContainer = buildNativeSearchBar()

        contentFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }

        webView = FeurWebView(this).apply {
            setBackgroundColor(MonochromeTokens.SURFACE)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        blockedOverlay = buildBlockedOverlay()
        searchEmptyOverlay = buildSearchEmptyOverlay()
        profileOverlay = buildProfileOverlay()
        floatingTimerPill = FloatingTimerPill(this, timerManager) {
            applySettingsAndReload()
        }

        contentFrame.addView(webView)
        contentFrame.addView(searchEmptyOverlay)
        contentFrame.addView(profileOverlay)
        contentFrame.addView(blockedOverlay)
        contentFrame.addView(floatingTimerPill.createView())

        bottomNavBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(MonochromeTokens.SURFACE)
            setPadding(
                MonochromeTokens.dp(this@MainActivity, 12f),
                MonochromeTokens.dp(this@MainActivity, 8f),
                MonochromeTokens.dp(this@MainActivity, 12f),
                MonochromeTokens.dp(this@MainActivity, 8f),
            )
        }

        val topDivider = View(this).apply {
            setBackgroundColor(MonochromeTokens.OUTLINE_VARIANT)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
        }
        val bottomDivider = View(this).apply {
            setBackgroundColor(MonochromeTokens.OUTLINE_VARIANT)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
        }

        chromeContainer.addView(topBar)
        chromeContainer.addView(searchBarContainer)
        chromeContainer.addView(topDivider)
        chromeContainer.addView(contentFrame)
        chromeContainer.addView(bottomDivider)
        chromeContainer.addView(bottomNavBar)

        fullscreenContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        rootContainer.addView(chromeContainer)
        rootContainer.addView(fullscreenContainer)
        setContentView(rootContainer)

        ViewCompat.setOnApplyWindowInsetsListener(chromeContainer) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            topBar.setPadding(
                bars.left + MonochromeTokens.dp(this, 16f),
                bars.top + MonochromeTokens.dp(this, 8f),
                bars.right + MonochromeTokens.dp(this, 12f),
                MonochromeTokens.dp(this, 8f),
            )
            searchBarContainer.setPadding(
                bars.left + MonochromeTokens.dp(this, 14f),
                MonochromeTokens.dp(this, 4f),
                bars.right + MonochromeTokens.dp(this, 14f),
                MonochromeTokens.dp(this, 10f),
            )
            bottomNavBar.setPadding(
                bars.left + MonochromeTokens.dp(this, 12f),
                MonochromeTokens.dp(this, 8f),
                bars.right + MonochromeTokens.dp(this, 12f),
                bars.bottom + MonochromeTokens.dp(this, 8f),
            )
            insets
        }
        ViewCompat.requestApplyInsets(chromeContainer)
    }

    private fun buildNativeSearchBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(MonochromeTokens.SURFACE)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setPadding(
                MonochromeTokens.dp(this@MainActivity, 14f),
                MonochromeTokens.dp(this@MainActivity, 4f),
                MonochromeTokens.dp(this@MainActivity, 14f),
                MonochromeTokens.dp(this@MainActivity, 10f),
            )
        }

        val unfocusedInputBg = MonochromeTokens.cardBackground(
            context = this@MainActivity,
            fillColor = MonochromeTokens.SURFACE_CONTAINER,
            radiusDp = MonochromeTokens.CORNER_FULL_DP,
            strokeColor = MonochromeTokens.OUTLINE_VARIANT,
            strokeWidthDp = 1f,
        )
        val focusedInputBg = MonochromeTokens.cardBackground(
            context = this@MainActivity,
            fillColor = MonochromeTokens.SURFACE_CONTAINER_HIGH,
            radiusDp = MonochromeTokens.CORNER_FULL_DP,
            strokeColor = MonochromeTokens.OUTLINE,
            strokeWidthDp = 1f,
        )

        searchInput = EditText(this).apply {
            hint = "Cari video atau @username…"
            setHintTextColor(MonochromeTokens.ON_SURFACE_VARIANT)
            setTextColor(MonochromeTokens.ON_SURFACE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            isSingleLine = true
            minHeight = MonochromeTokens.dp(this@MainActivity, 42f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(
                MonochromeTokens.dp(this@MainActivity, 16f),
                MonochromeTokens.dp(this@MainActivity, 10f),
                MonochromeTokens.dp(this@MainActivity, 14f),
                MonochromeTokens.dp(this@MainActivity, 10f),
            )
            background = unfocusedInputBg
            setOnFocusChangeListener { v, hasFocus ->
                v.background = if (hasFocus) focusedInputBg else unfocusedInputBg
            }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                    submitSearchQuery()
                    true
                } else {
                    false
                }
            }
        }

        val submitBtn = TextView(this).apply {
            text = "Cari"
            setTextColor(MonochromeTokens.ON_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            minHeight = MonochromeTokens.dp(this@MainActivity, 42f)
            setPadding(
                MonochromeTokens.dp(this@MainActivity, 18f),
                MonochromeTokens.dp(this@MainActivity, 10f),
                MonochromeTokens.dp(this@MainActivity, 18f),
                MonochromeTokens.dp(this@MainActivity, 10f),
            )
            background = MonochromeTokens.roundedSurface(
                this@MainActivity,
                MonochromeTokens.PRIMARY,
                MonochromeTokens.CORNER_FULL_DP,
                MonochromeTokens.CORNER_FULL_DP,
            )
            setOnClickListener { submitSearchQuery() }
        }

        bar.addView(
            searchInput,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = MonochromeTokens.dp(this@MainActivity, 8f)
            },
        )
        bar.addView(submitBtn)
        return bar
    }

    private fun buildSearchEmptyOverlay(): LinearLayout {
        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(MonochromeTokens.SCRIM)
            setPadding(
                MonochromeTokens.dp(this@MainActivity, 28f),
                MonochromeTokens.dp(this@MainActivity, 28f),
                MonochromeTokens.dp(this@MainActivity, 28f),
                MonochromeTokens.dp(this@MainActivity, 28f),
            )
            visibility = View.GONE
            isClickable = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = MonochromeTokens.cardBackground(
                context = this@MainActivity,
                fillColor = MonochromeTokens.SURFACE_CONTAINER,
                radiusDp = MonochromeTokens.CORNER_XL_DP,
                strokeColor = MonochromeTokens.OUTLINE_VARIANT,
                strokeWidthDp = 1f,
            )
            setPadding(
                MonochromeTokens.dp(this@MainActivity, 24f),
                MonochromeTokens.dp(this@MainActivity, 24f),
                MonochromeTokens.dp(this@MainActivity, 24f),
                MonochromeTokens.dp(this@MainActivity, 20f),
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        card.addView(MonochromeTokens.makeTitleLarge(this, "Search TikTok"))
        card.addView(
            MonochromeTokens.makeBody(
                this,
                "Ketik kata kunci di kotak pencarian di atas untuk mencari video, atau ketik @username untuk langsung membuka profil kreator dalam tampilan Monochrome Dark.",
            ).apply {
                setPadding(0, MonochromeTokens.dp(this@MainActivity, 10f), 0, MonochromeTokens.dp(this@MainActivity, 18f))
            }
        )
        card.addView(
            MonochromeTokens.makePillButton(this, "Mulai mengetik", MonochromeTokens.ButtonStyle.FILLED) {
                focusSearchInput()
            }
        )
        overlay.addView(card)
        return overlay
    }

    private fun buildProfileOverlay(): LinearLayout {
        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(MonochromeTokens.SCRIM)
            setPadding(
                MonochromeTokens.dp(this@MainActivity, 28f),
                MonochromeTokens.dp(this@MainActivity, 28f),
                MonochromeTokens.dp(this@MainActivity, 28f),
                MonochromeTokens.dp(this@MainActivity, 28f),
            )
            visibility = View.GONE
            isClickable = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = MonochromeTokens.cardBackground(
                context = this@MainActivity,
                fillColor = MonochromeTokens.SURFACE_CONTAINER,
                radiusDp = MonochromeTokens.CORNER_XL_DP,
                strokeColor = MonochromeTokens.OUTLINE_VARIANT,
                strokeWidthDp = 1f,
            )
            setPadding(
                MonochromeTokens.dp(this@MainActivity, 24f),
                MonochromeTokens.dp(this@MainActivity, 24f),
                MonochromeTokens.dp(this@MainActivity, 24f),
                MonochromeTokens.dp(this@MainActivity, 20f),
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        card.addView(MonochromeTokens.makeTitleLarge(this, "Profile"))
        profileOverlaySubtitle = MonochromeTokens.makeBody(
            this,
            "Login ke akun TikTok Anda menggunakan Email, Username, atau No. HP (bisa pakai kode verifikasi ke Gmail).\n\nCatatan: Tombol 'Lanjutkan dengan Google' diblokir oleh kebijakan keamanan Google di dalam WebView.",
        ).apply {
            setPadding(0, MonochromeTokens.dp(this@MainActivity, 10f), 0, MonochromeTokens.dp(this@MainActivity, 20f))
        }
        card.addView(profileOverlaySubtitle)

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val gap = MonochromeTokens.dp(this, 8f)
        val loginBtn = MonochromeTokens.makePillButton(
            this,
            "Login Email / HP",
            MonochromeTokens.ButtonStyle.FILLED,
        ) {
            hideAllOverlays()
            navigateToUrl("https://www.tiktok.com/login/phone-or-email/email")
        }
        val openHandleBtn = MonochromeTokens.makePillButton(
            this,
            "Cari @user",
            MonochromeTokens.ButtonStyle.OUTLINED,
        ) {
            openSearchTab(focusInput = true, prefill = "@")
        }
        actions.addView(
            loginBtn,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = gap },
        )
        actions.addView(openHandleBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(actions)

        overlay.addView(card)
        return overlay
    }

    private fun buildBlockedOverlay(): LinearLayout {
        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(MonochromeTokens.SCRIM)
            setPadding(
                MonochromeTokens.dp(this@MainActivity, 28f),
                MonochromeTokens.dp(this@MainActivity, 28f),
                MonochromeTokens.dp(this@MainActivity, 28f),
                MonochromeTokens.dp(this@MainActivity, 28f),
            )
            visibility = View.GONE
            isClickable = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = MonochromeTokens.cardBackground(
                context = this@MainActivity,
                fillColor = MonochromeTokens.SURFACE_CONTAINER,
                radiusDp = MonochromeTokens.CORNER_XL_DP,
                strokeColor = MonochromeTokens.OUTLINE_VARIANT,
                strokeWidthDp = 1f,
            )
            setPadding(
                MonochromeTokens.dp(this@MainActivity, 24f),
                MonochromeTokens.dp(this@MainActivity, 24f),
                MonochromeTokens.dp(this@MainActivity, 24f),
                MonochromeTokens.dp(this@MainActivity, 20f),
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        blockedTitle = MonochromeTokens.makeTitleLarge(this, "Surface blocked")
        blockedMessage = MonochromeTokens.makeBody(this, "Blocked by FeurTok.").apply {
            setPadding(0, MonochromeTokens.dp(this@MainActivity, 10f), 0, MonochromeTokens.dp(this@MainActivity, 20f))
        }

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val gap = MonochromeTokens.dp(this, 8f)
        val goSafeBtn = MonochromeTokens.makePillButton(
            this,
            "Go to safe tab",
            MonochromeTokens.ButtonStyle.FILLED,
        ) {
            hideBlockedOverlay()
            val landing = config.snapshot().effectiveLandingTab()
            navigateToTab(landing)
        }
        val openSettingsBtn = MonochromeTokens.makePillButton(
            this,
            "Settings",
            MonochromeTokens.ButtonStyle.OUTLINED,
        ) {
            openSettings()
        }
        actions.addView(
            goSafeBtn,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = gap
            },
        )
        actions.addView(openSettingsBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        card.addView(blockedTitle)
        card.addView(blockedMessage)
        card.addView(actions)
        overlay.addView(card)
        return overlay
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        // Enable viewport meta support so our injected `width=device-width, initial-scale=1.0`
        // meta tag locks layout strictly to exact phone width (paired with FeurWebView horizontal lock).
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.setSupportZoom(false)
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.setSupportMultipleWindows(false)
        webView.isHorizontalScrollBarEnabled = false
        webView.isVerticalScrollBarEnabled = true
        webView.overScrollMode = View.OVER_SCROLL_NEVER
        webView.lockHorizontalScroll = true

        // Build a clean Desktop Chrome User-Agent synchronized with the device WebView's
        // actual Chromium version (stripped of `; wv`, `Version/X.Y`, `Android`, and `Mobile`)
        // so www.tiktok.com serves the full Desktop Web App (FYP/Following JSON feeds,
        // interactive Search, full Profile video grid, and no mobile bottom navbar).
        val rawUa = try {
            WebSettings.getDefaultUserAgent(this)
        } catch (_: Throwable) {
            settings.userAgentString
        }
        settings.userAgentString = RequestFilter.buildDesktopUserAgent(rawUa)

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        // Install fetch/XHR capture hook & viewport lock at document-start BEFORE any TikTok JS executes.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            documentStartHookHandler?.remove()
            documentStartHookHandler = WebViewCompat.addDocumentStartJavaScript(
                webView,
                TikTokScriptBuilder.buildDocumentStartHookScript(),
                setOf("https://www.tiktok.com", "https://m.tiktok.com", "https://tiktok.com"),
            )
        }

        webView.addJavascriptInterface(
            FeurTokJsBridge(
                onUrlChangedCallback = { url -> handleSoftUrlChange(url) },
                onSurfaceBlockedCallback = { key ->
                    val surface = Surface.fromKey(key) ?: return@FeurTokJsBridge
                    handleBlockedSurface(surface)
                },
                onWatchModeChangedCallback = { open ->
                    isWatchModeOpen = open
                },
                onUserProfileDetectedCallback = { uniqueId ->
                    if (isValidProfileHandle(uniqueId)) {
                        loggedInUsername = uniqueId
                        prefs.edit().putString(KEY_LAST_PROFILE_USER, uniqueId).apply()
                        if (activeTab == NavTab.PROFILE && profileOverlay.visibility == View.VISIBLE) {
                            hideAllOverlays()
                            if (!isAlreadyOnProfileUrl(uniqueId)) {
                                navigateToUrl("https://www.tiktok.com/@$uniqueId")
                            }
                        }
                    }
                },
                onPageBatchSizeChangedCallback = { size ->
                    config.setPageBatchSize(size)
                },
                onVerificationCompletedCallback = {
                    flushWebViewCookies()
                    val now = System.currentTimeMillis()
                    if (activeTab == NavTab.PROFILE && now - lastVerificationCompletedAtMs > VERIFICATION_RELOAD_COOLDOWN_MS) {
                        lastVerificationCompletedAtMs = now
                        val handle = loggedInUsername
                        if (isValidProfileHandle(handle)) {
                            val safeHandle = handle!!
                            if (!isAlreadyOnProfileUrl(safeHandle)) {
                                navigateToUrl("https://www.tiktok.com/@$safeHandle")
                            }
                        }
                    }
                },
            ),
            "FeurTokBridge",
        )

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?,
            ): WebResourceResponse? {
                val url = request?.url?.toString() ?: return null
                val snap = config.snapshot()
                val effectiveBlocked = timerManager.effectiveBlockedSurfaces(snap)
                if (RequestFilter.shouldBlockSubresource(url, effectiveBlocked, snap.blockTelemetry)) {
                    return WebResourceResponse(
                        "text/plain",
                        "utf-8",
                        204,
                        "Blocked by FeurTok",
                        mapOf("X-FeurTok-Blocked" to "1"),
                        ByteArrayInputStream(ByteArray(0)),
                    )
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
            ): Boolean {
                val url = request?.url?.toString() ?: return false
                val uri = Uri.parse(url)
                val scheme = uri.scheme?.lowercase() ?: return false
                if (scheme != "http" && scheme != "https") {
                    return true
                }
                val host = uri.host?.lowercase() ?: return false
                if (!RequestFilter.isTikTokHost(host) &&
                    !RequestFilter.isAuthHost(host) &&
                    !RequestFilter.isSecurityOrVerificationHost(host)
                ) {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                    return true
                }
                return evaluateAndApplyNavigation(url)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                injectFeurTokScript()
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                flushWebViewCookies()
                injectFeurTokScript()
                resetScrollIsolation()
                if (url != null) {
                    handleSoftUrlChange(url)
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null) return
                if (customView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                customView = view
                customViewCallback = callback
                chromeContainer.visibility = View.GONE
                fullscreenContainer.addView(
                    view,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
                fullscreenContainer.visibility = View.VISIBLE
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
                setImmersiveMode(true)
            }

            override fun onHideCustomView() {
                exitFullscreenVideo()
            }
        }
    }

    private fun registerBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (customView != null) {
                        exitFullscreenVideo()
                        return
                    }
                    if (blockedOverlay.visibility == View.VISIBLE ||
                        searchEmptyOverlay.visibility == View.VISIBLE ||
                        profileOverlay.visibility == View.VISIBLE
                    ) {
                        hideAllOverlays()
                        navigateToTab(config.snapshot().effectiveLandingTab())
                        return
                    }
                    webView.evaluateJavascript(
                        "(function(){return typeof window.__feurtokHandleBack==='function' && window.__feurtokHandleBack();})();"
                    ) { result ->
                        if (result == "true") return@evaluateJavascript
                        if (webView.canGoBack()) {
                            webView.goBack()
                        } else {
                            finish()
                        }
                    }
                }
            },
        )
    }

    private fun navigateToTab(tab: NavTab) {
        activeTab = tab
        hideAllOverlays()
        updateSearchBarVisibility()
        rebuildBottomNavBar()

        when (tab) {
            NavTab.SEARCH -> openSearchTab(focusInput = false)
            NavTab.PROFILE -> openProfileTab()
            NavTab.FYP, NavTab.FOLLOWING -> navigateToUrl(tab.url)
        }
    }

    private fun openSearchTab(focusInput: Boolean, prefill: String? = null) {
        activeTab = NavTab.SEARCH
        hideAllOverlays()
        updateSearchBarVisibility()
        rebuildBottomNavBar()

        if (prefill != null) {
            searchInput.setText(prefill)
            searchInput.setSelection(prefill.length)
        }

        val currentUrl = webView.url ?: ""
        val hasActiveSearchResults = currentUrl.contains("/search?q=") && prefill == null
        if (!hasActiveSearchResults) {
            searchEmptyOverlay.visibility = View.VISIBLE
        }
        if (focusInput) {
            focusSearchInput()
        }
    }

    private fun openProfileTab() {
        activeTab = NavTab.PROFILE
        hideAllOverlays()
        updateSearchBarVisibility()
        rebuildBottomNavBar()

        val handle = loggedInUsername
        if (isValidProfileHandle(handle)) {
            val safeHandle = handle!!
            if (!isAlreadyOnProfileUrl(safeHandle)) {
                navigateToUrl("https://www.tiktok.com/@$safeHandle")
            }
            return
        }
        // Show the monochrome Profile card immediately so the tab stays on Profile while we
        // check if a logged-in session already exists in WebView.
        profileOverlay.visibility = View.VISIBLE
        webView.evaluateJavascript(
            "(function(){try{var u=document.getElementById('__UNIVERSAL_DATA_FOR_REHYDRATION__');if(u){var d=JSON.parse(u.textContent);var id=d&&d.__DEFAULT_SCOPE__&&d.__DEFAULT_SCOPE__['webapp.app-context']&&d.__DEFAULT_SCOPE__['webapp.app-context'].user&&d.__DEFAULT_SCOPE__['webapp.app-context'].user.uniqueId;if(id)return id;}var a=document.querySelector('a[data-e2e=\"nav-profile\"]');if(a){var m=(a.getAttribute('href')||'').match(/^\\/@([^/?#]+)/);if(m)return m[1];}}catch(e){}return '';})();"
        ) { raw ->
            val cleaned = raw?.trim()?.trim('"')?.removePrefix("@").orEmpty()
            if (isValidProfileHandle(cleaned) && activeTab == NavTab.PROFILE) {
                loggedInUsername = cleaned
                prefs.edit().putString(KEY_LAST_PROFILE_USER, cleaned).apply()
                hideAllOverlays()
                if (!isAlreadyOnProfileUrl(cleaned)) {
                    navigateToUrl("https://www.tiktok.com/@$cleaned")
                }
            }
        }
    }

    private fun isAlreadyOnProfileUrl(handle: String): Boolean {
        val current = webView.url ?: return false
        val uri = try {
            Uri.parse(current)
        } catch (_: Throwable) {
            return false
        }
        val path = uri.path?.trimEnd('/') ?: return false
        return path.equals("/@$handle", ignoreCase = true)
    }

    private fun isValidProfileHandle(handle: String?): Boolean {
        if (handle.isNullOrBlank()) return false
        val h = handle.trim().lowercase()
        if (h == "null" || h == "_" || h == "profile" || h == "foryou" || h == "following" || h == "search" || h == "login") {
            return false
        }
        return h.all { it.isLetterOrDigit() || it == '.' || it == '_' || it == '-' }
    }

    private fun submitSearchQuery() {
        val query = searchInput.text?.toString().orEmpty()
        val url = RequestFilter.buildSearchUrl(query) ?: return
        hideKeyboard()
        hideAllOverlays()
        if (url.contains("/@") && !url.contains("/search?")) {
            activeTab = NavTab.PROFILE
            updateSearchBarVisibility()
            rebuildBottomNavBar()
        }
        navigateToUrl(url)
    }

    private fun focusSearchInput() {
        searchInput.requestFocus()
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(searchInput.windowToken, 0)
    }

    private fun updateSearchBarVisibility() {
        searchBarContainer.visibility = if (activeTab == NavTab.SEARCH) View.VISIBLE else View.GONE
    }

    private fun navigateToUrl(url: String) {
        if (!evaluateAndApplyNavigation(url)) {
            hideAllOverlays()
            webView.loadUrl(url)
        }
    }

    private fun evaluateAndApplyNavigation(url: String): Boolean {
        val snap = config.snapshot()
        val effectiveBlocked = timerManager.effectiveBlockedSurfaces(snap)
        return when (
            val decision = RequestFilter.evaluateNavigation(
                rawUrl = url,
                effectiveBlocked = effectiveBlocked,
                landingTab = snap.effectiveLandingTab(),
            )
        ) {
            is NavigationDecision.Allow -> {
                hideBlockedOverlay()
                false
            }
            is NavigationDecision.Redirect -> {
                hideBlockedOverlay()
                webView.loadUrl(decision.url)
                true
            }
            is NavigationDecision.BlockedPage -> {
                showBlockedOverlay(decision.title, decision.message)
                true
            }
        }
    }

    private fun handleSoftUrlChange(url: String) {
        // Never let background WebView URL events hijack active native overlays (Search empty prompt / Profile card).
        val overlayVisible = searchEmptyOverlay.visibility == View.VISIBLE ||
            profileOverlay.visibility == View.VISIBLE ||
            blockedOverlay.visibility == View.VISIBLE
        if (!overlayVisible && url != lastHandledWebUrl) {
            lastHandledWebUrl = url
            val detected = RequestFilter.detectActiveTab(url)
            if (detected != null && detected != activeTab) {
                activeTab = detected
                updateSearchBarVisibility()
                rebuildBottomNavBar()
            }
        }
        if (overlayVisible) return
        val snap = config.snapshot()
        val effectiveBlocked = timerManager.effectiveBlockedSurfaces(snap)
        when (
            val decision = RequestFilter.evaluateNavigation(
                rawUrl = url,
                effectiveBlocked = effectiveBlocked,
                landingTab = snap.effectiveLandingTab(),
            )
        ) {
            is NavigationDecision.Redirect -> webView.loadUrl(decision.url)
            is NavigationDecision.BlockedPage -> showBlockedOverlay(decision.title, decision.message)
            is NavigationDecision.Allow -> Unit
        }
    }

    private fun handleBlockedSurface(surface: Surface) {
        val snap = config.snapshot()
        val effectiveBlocked = timerManager.effectiveBlockedSurfaces(snap)
        if (surface !in effectiveBlocked) return
        val landing = snap.effectiveLandingTab()
        if (surface == Surface.FYP_FEED && landing != NavTab.FYP) {
            navigateToTab(landing)
        } else {
            showBlockedOverlay(
                title = "${surface.title} blocked",
                message = "Blocked by FeurTok. Open Settings to adjust your filters or start an Unlock timer session.",
            )
        }
    }

    private fun injectFeurTokScript() {
        val snap = config.snapshot()
        val effectiveBlocked = timerManager.effectiveBlockedSurfaces(snap)
        val js = TikTokScriptBuilder.buildInjectionScript(
            effectiveBlocked = effectiveBlocked,
            feedLayout = snap.feedLayout,
            pageBatchSize = snap.pageBatchSize,
            videoLinkBehavior = snap.videoLinkBehavior,
            forcePureDark = snap.forcePureDark,
            backgroundPlayback = snap.backgroundPlayback,
        )
        webView.evaluateJavascript(js, null)
    }

    private fun openSettings() {
        SettingsDialog(
            context = this,
            config = config,
            timerManager = timerManager,
            onApplyChanges = { applySettingsAndReload() },
            onCheckUpdatesNow = {
                UpdateChecker.check(this, manual = true) {
                    hasUpdateAvailable = true
                    updateSettingsBadge()
                }
            },
        ).show()
    }

    private fun applySettingsAndReload() {
        applyDisplayAndNavConfig()
        floatingTimerPill.refresh()
        val current = webView.url ?: config.snapshot().effectiveLandingTab().url
        if (!evaluateAndApplyNavigation(current)) {
            injectFeurTokScript()
        }
    }

    private fun applyDisplayAndNavConfig() {
        val snap = config.snapshot()
        webView.backgroundPlaybackEnabled = snap.backgroundPlayback
        MonochromeTokens.applyGrayscale(rootContainer, snap.grayscale)
        rebuildBottomNavBar()
    }

    private fun rebuildBottomNavBar() {
        bottomNavBar.removeAllViews()
        val visibleTabs = config.snapshot().visibleTabs()
        visibleTabs.forEachIndexed { index, tab ->
            val isSelected = tab == activeTab
            val btn = TextView(this).apply {
                text = tab.label
                setTextColor(if (isSelected) MonochromeTokens.ON_PRIMARY else MonochromeTokens.ON_SURFACE_VARIANT)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.create(if (isSelected) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
                gravity = Gravity.CENTER
                minHeight = MonochromeTokens.dp(this@MainActivity, 44f)
                setPadding(
                    MonochromeTokens.dp(this@MainActivity, 10f),
                    MonochromeTokens.dp(this@MainActivity, 8f),
                    MonochromeTokens.dp(this@MainActivity, 10f),
                    MonochromeTokens.dp(this@MainActivity, 8f),
                )
                background = MonochromeTokens.roundedSurface(
                    context = this@MainActivity,
                    fillColor = if (isSelected) MonochromeTokens.PRIMARY else Color.TRANSPARENT,
                    topRadiusDp = MonochromeTokens.CORNER_FULL_DP,
                    bottomRadiusDp = MonochromeTokens.CORNER_FULL_DP,
                )
                setOnClickListener { navigateToTab(tab) }
                if (index == 0) {
                    setOnLongClickListener {
                        openSettings()
                        true
                    }
                }
            }
            bottomNavBar.addView(
                btn,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index > 0) marginStart = MonochromeTokens.dp(this@MainActivity, 4f)
                },
            )
        }
    }

    private fun showBlockedOverlay(title: String, message: String) {
        blockedTitle.text = title
        blockedMessage.text = message
        blockedOverlay.visibility = View.VISIBLE
    }

    private fun hideBlockedOverlay() {
        blockedOverlay.visibility = View.GONE
    }

    private fun hideAllOverlays() {
        blockedOverlay.visibility = View.GONE
        searchEmptyOverlay.visibility = View.GONE
        profileOverlay.visibility = View.GONE
    }

    private fun updateSettingsBadge() {
        settingsButton.text = if (hasUpdateAvailable) "Settings •" else "Settings"
    }

    private fun exitFullscreenVideo() {
        val view = customView ?: return
        fullscreenContainer.removeView(view)
        fullscreenContainer.visibility = View.GONE
        chromeContainer.visibility = View.VISIBLE
        customView = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        setImmersiveMode(false)
    }

    private fun setImmersiveMode(enabled: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (enabled) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun showOnboardingCard() {
        config.markOnboardingSeen()
        MonochromeTokens.showMonochromeCard(
            context = this,
            title = "Welcome to FeurTok",
            body = "Your TikTok FYP is transformed into a YouTube-style thumbnail grid with explicit pagination — zero infinite scrolling, zero auto-advance, and an intentional Watch view with Up Next recommendations.\n\nTap Settings in the top bar (or long-press the first bottom tab) to adjust batch size, layout, Unlock timer, or Permanent lock.",
            primaryLabel = "Start browsing",
            secondaryLabel = "Open settings",
            onPrimary = {},
            onSecondary = { openSettings() },
        )
    }

    private fun resetScrollIsolation() {
        webView.evaluateJavascript(
            "(function(){if(typeof window.__feurtokResetScrollIsolation==='function'){window.__feurtokResetScrollIsolation();}})();",
            null,
        )
    }

    private fun flushWebViewCookies() {
        try {
            CookieManager.getInstance().flush()
        } catch (_: Throwable) {
            // Ignore when WebView cookie store is not initialized yet on edge devices.
        }
    }

    private fun extractInitialUrl(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_VIEW) return null
        val data = intent.dataString ?: return null
        return data.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    companion object {
        private const val KEY_LAST_PROFILE_USER = "last_profile_username"
        private const val VERIFICATION_RELOAD_COOLDOWN_MS = 10_000L
    }
}
