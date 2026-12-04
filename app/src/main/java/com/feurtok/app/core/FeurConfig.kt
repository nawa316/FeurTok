package com.feurtok.app.core

import android.content.SharedPreferences

/**
 * Simple key-value storage abstraction so configuration and timer logic
 * can be unit-tested cleanly on the JVM without Android framework mocks.
 */
interface KeyValueStore {
    fun getBoolean(key: String, defaultValue: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)
    fun getInt(key: String, defaultValue: Int): Int
    fun putInt(key: String, value: Int)
    fun getLong(key: String, defaultValue: Long): Long
    fun putLong(key: String, value: Long)
    fun getString(key: String, defaultValue: String?): String?
    fun putString(key: String, value: String?)
    fun getStringSet(key: String, defaultValue: Set<String>): Set<String>
    fun putStringSet(key: String, value: Set<String>)
}

class SharedPreferencesStore(private val prefs: SharedPreferences) : KeyValueStore {
    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        prefs.getBoolean(key, defaultValue)

    override fun putBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    override fun getInt(key: String, defaultValue: Int): Int =
        prefs.getInt(key, defaultValue)

    override fun putInt(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
    }

    override fun getLong(key: String, defaultValue: Long): Long =
        prefs.getLong(key, defaultValue)

    override fun putLong(key: String, value: Long) {
        prefs.edit().putLong(key, value).apply()
    }

    override fun getString(key: String, defaultValue: String?): String? =
        prefs.getString(key, defaultValue)

    override fun putString(key: String, value: String?) {
        prefs.edit().putString(key, value).apply()
    }

    override fun getStringSet(key: String, defaultValue: Set<String>): Set<String> =
        prefs.getStringSet(key, defaultValue)?.toSet() ?: defaultValue

    override fun putStringSet(key: String, value: Set<String>) {
        prefs.edit().putStringSet(key, value.toSet()).apply()
    }
}

enum class Surface(
    val key: String,
    val title: String,
    val description: String,
    val defaultBlocked: Boolean,
    val lockable: Boolean = true,
) {
    INFINITE_SCROLL(
        key = "infinite_scroll",
        title = "Infinite scroll & swipe feed",
        description = "Replace vertical swipe FYP with a YouTube-style paginated thumbnail grid",
        defaultBlocked = true,
    ),
    AUTO_ADVANCE(
        key = "auto_advance",
        title = "Auto-advance & feed autoplay",
        description = "Stop videos from auto-playing in the feed or auto-skipping to the next video",
        defaultBlocked = true,
    ),
    LIVE(
        key = "live",
        title = "TikTok LIVE",
        description = "Block LIVE streams, LIVE rooms, and LIVE badges",
        defaultBlocked = true,
    ),
    SHOP(
        key = "shop",
        title = "Shop & Explore",
        description = "Block TikTok Shop, Mall, and Explore discovery pages",
        defaultBlocked = true,
    ),
    ADS(
        key = "ads",
        title = "Ads & sponsored posts",
        description = "Block ad network requests and strip sponsored cards from FYP batches",
        defaultBlocked = true,
    ),
    FYP_FEED(
        key = "fyp_feed",
        title = "Hide FYP completely",
        description = "Strict mode: block the For You page entirely (even in YouTube grid mode)",
        defaultBlocked = false,
    ),
    RELATED_VIDEOS(
        key = "related_videos",
        title = "Up Next recommendations",
        description = "Hide the YouTube-style Up Next list below/beside the video player",
        defaultBlocked = false,
    ),
    COMMENTS(
        key = "comments",
        title = "Comments",
        description = "Hide comment sections and comment counters on video watch pages",
        defaultBlocked = false,
    ),
    VANITY_COUNTS(
        key = "vanity_counts",
        title = "Like & view counts",
        description = "Hide view, like, and share counts on thumbnails and watch pages",
        defaultBlocked = false,
    );

    companion object {
        fun fromKey(key: String): Surface? = entries.firstOrNull { it.key == key }
        fun defaultBlockedSet(): Set<Surface> = entries.filter { it.defaultBlocked }.toSet()
    }
}

enum class NavTab(
    val key: String,
    val label: String,
    val url: String,
    val defaultHidden: Boolean,
) {
    FYP(
        key = "fyp",
        label = "FYP",
        url = "https://www.tiktok.com/foryou",
        defaultHidden = false,
    ),
    FOLLOWING(
        key = "following",
        label = "Following",
        url = "https://www.tiktok.com/following",
        defaultHidden = false,
    ),
    SEARCH(
        key = "search",
        label = "Search",
        url = "https://www.tiktok.com/search",
        defaultHidden = false,
    ),
    PROFILE(
        key = "profile",
        label = "Profile",
        url = "https://www.tiktok.com/profile",
        defaultHidden = false,
    );

    companion object {
        fun fromKey(key: String): NavTab? = entries.firstOrNull { it.key == key }
        fun defaultHiddenSet(): Set<NavTab> = entries.filter { it.defaultHidden }.toSet()
    }
}

enum class FeedLayout(val key: String, val label: String, val description: String) {
    GRID_2COL(
        key = "grid_2col",
        label = "Thumbnail grid (2-4 columns)",
        description = "Browse FYP as a multi-column thumbnail grid like YouTube desktop/tablet",
    ),
    LIST_1COL(
        key = "list_1col",
        label = "Single column (YouTube mobile)",
        description = "Show one large card at a time with full title and creator details",
    );

    companion object {
        fun fromKey(key: String?): FeedLayout =
            entries.firstOrNull { it.key == key } ?: GRID_2COL
    }
}

enum class VideoLinkBehavior(val key: String, val label: String, val description: String) {
    WATCH_VIEW(
        key = "watch_view",
        label = "Open in FeurTok Watch view",
        description = "Play in the distraction-free player with Up Next list and no swipe-next",
    ),
    NATIVE_CLEAN(
        key = "native_clean",
        label = "Open clean TikTok page",
        description = "Use TikTok's own video page with app upsells and swipe-next removed",
    );

    companion object {
        fun fromKey(key: String?): VideoLinkBehavior =
            entries.firstOrNull { it.key == key } ?: WATCH_VIEW
    }
}

data class ConfigSnapshot(
    val blockedSurfaces: Set<Surface>,
    val feedLayout: FeedLayout,
    val pageBatchSize: Int,
    val videoLinkBehavior: VideoLinkBehavior,
    val hiddenTabs: Set<NavTab>,
    val landingTab: NavTab,
    val blockTelemetry: Boolean,
    val grayscale: Boolean,
    val forcePureDark: Boolean,
    val backgroundPlayback: Boolean,
    val autoUpdateCheck: Boolean,
    val permanentLock: Boolean,
    val frozenBlockedSurfaces: Set<Surface>,
) {
    fun visibleTabs(): List<NavTab> {
        val visible = NavTab.entries.filter { it !in hiddenTabs }
        return if (visible.isEmpty()) listOf(NavTab.FYP) else visible
    }

    fun effectiveLandingTab(): NavTab {
        val visible = visibleTabs()
        val preferred = if (landingTab in visible) landingTab else visible.first()
        if (preferred == NavTab.FYP && Surface.FYP_FEED in blockedSurfaces) {
            return visible.firstOrNull { it != NavTab.FYP } ?: preferred
        }
        return preferred
    }

    fun isSurfaceFrozen(surface: Surface): Boolean =
        permanentLock && surface.lockable && surface in frozenBlockedSurfaces
}

/**
 * Manages FeurTok user preferences and Permanent Lock semantics.
 *
 * Permanent Lock follows FeurTube's session-snapshot model:
 * - Surfaces frozen in [frozenBlockedSurfaces] cannot be unblocked without reinstalling.
 * - New blocks toggled ON during an open settings session can still be toggled back OFF
 *   until [commitSettingsSession] is called (e.g., when tapping Done).
 * - Privacy/telemetry, layout, batch size, and display preferences stay reversible.
 */
class FeurConfig(private val store: KeyValueStore) {

    fun snapshot(): ConfigSnapshot {
        val blocked = Surface.entries.filter { isBlocked(it) }.toSet()
        val hidden = NavTab.entries.filter { isTabHidden(it) }.toSet()
        val landing = NavTab.fromKey(store.getString(KEY_LANDING_TAB, NavTab.FYP.key) ?: "")
            ?: NavTab.FYP
        val frozenKeys = store.getStringSet(KEY_FROZEN_SURFACES, emptySet())
        val frozen = frozenKeys.mapNotNull { Surface.fromKey(it) }.toSet()
        val batchSize = store.getInt(KEY_PAGE_BATCH_SIZE, DEFAULT_PAGE_BATCH_SIZE)
            .coerceIn(MIN_PAGE_BATCH_SIZE, MAX_PAGE_BATCH_SIZE)

        return ConfigSnapshot(
            blockedSurfaces = blocked,
            feedLayout = FeedLayout.fromKey(store.getString(KEY_FEED_LAYOUT, FeedLayout.GRID_2COL.key)),
            pageBatchSize = batchSize,
            videoLinkBehavior = VideoLinkBehavior.fromKey(
                store.getString(KEY_VIDEO_LINK_BEHAVIOR, VideoLinkBehavior.WATCH_VIEW.key)
            ),
            hiddenTabs = hidden,
            landingTab = landing,
            blockTelemetry = store.getBoolean(KEY_BLOCK_TELEMETRY, true),
            grayscale = store.getBoolean(KEY_GRAYSCALE, false),
            forcePureDark = store.getBoolean(KEY_FORCE_PURE_DARK, true),
            backgroundPlayback = store.getBoolean(KEY_BACKGROUND_PLAYBACK, true),
            autoUpdateCheck = store.getBoolean(KEY_AUTO_UPDATE_CHECK, true),
            permanentLock = store.getBoolean(KEY_PERMANENT_LOCK, false),
            frozenBlockedSurfaces = frozen,
        )
    }

    fun isBlocked(surface: Surface): Boolean =
        store.getBoolean(surfacePrefKey(surface), surface.defaultBlocked)

    /**
     * Updates a surface block toggle. Returns false if blocked by Permanent Lock.
     */
    fun setBlocked(surface: Surface, blocked: Boolean): Boolean {
        val snap = snapshot()
        if (!blocked && snap.isSurfaceFrozen(surface)) {
            return false
        }
        store.putBoolean(surfacePrefKey(surface), blocked)
        return true
    }

    fun setFeedLayout(layout: FeedLayout) {
        store.putString(KEY_FEED_LAYOUT, layout.key)
    }

    fun setPageBatchSize(size: Int) {
        val clamped = size.coerceIn(MIN_PAGE_BATCH_SIZE, MAX_PAGE_BATCH_SIZE)
        store.putInt(KEY_PAGE_BATCH_SIZE, clamped)
    }

    fun setVideoLinkBehavior(behavior: VideoLinkBehavior) {
        store.putString(KEY_VIDEO_LINK_BEHAVIOR, behavior.key)
    }

    fun isTabHidden(tab: NavTab): Boolean =
        store.getBoolean(tabHiddenPrefKey(tab), tab.defaultHidden)

    /**
     * Hides or shows a bottom navigation tab. Ensures at least one tab stays visible
     * so navigation and settings remain reachable.
     */
    fun setTabHidden(tab: NavTab, hidden: Boolean): Boolean {
        if (hidden) {
            val visibleAfter = NavTab.entries.count { it != tab && !isTabHidden(it) }
            if (visibleAfter == 0) return false
        }
        store.putBoolean(tabHiddenPrefKey(tab), hidden)
        return true
    }

    fun setLandingTab(tab: NavTab): Boolean {
        if (isTabHidden(tab)) return false
        store.putString(KEY_LANDING_TAB, tab.key)
        return true
    }

    fun setBlockTelemetry(enabled: Boolean) {
        store.putBoolean(KEY_BLOCK_TELEMETRY, enabled)
    }

    fun setGrayscale(enabled: Boolean) {
        store.putBoolean(KEY_GRAYSCALE, enabled)
    }

    fun setForcePureDark(enabled: Boolean) {
        store.putBoolean(KEY_FORCE_PURE_DARK, enabled)
    }

    fun setBackgroundPlayback(enabled: Boolean) {
        store.putBoolean(KEY_BACKGROUND_PLAYBACK, enabled)
    }

    fun setAutoUpdateCheck(enabled: Boolean) {
        store.putBoolean(KEY_AUTO_UPDATE_CHECK, enabled)
    }

    fun enablePermanentLock() {
        store.putBoolean(KEY_PERMANENT_LOCK, true)
        commitSettingsSession()
    }

    /**
     * Captures all currently blocked lockable surfaces into the permanent frozen set
     * when Permanent Lock is active.
     */
    fun commitSettingsSession() {
        if (!store.getBoolean(KEY_PERMANENT_LOCK, false)) return
        val existingFrozen = store.getStringSet(KEY_FROZEN_SURFACES, emptySet())
        val currentlyBlocked = Surface.entries
            .filter { it.lockable && isBlocked(it) }
            .map { it.key }
            .toSet()
        store.putStringSet(KEY_FROZEN_SURFACES, existingFrozen + currentlyBlocked)
    }

    fun hasSeenOnboarding(): Boolean = store.getBoolean(KEY_SEEN_ONBOARDING, false)

    fun markOnboardingSeen() {
        store.putBoolean(KEY_SEEN_ONBOARDING, true)
    }

    private fun surfacePrefKey(surface: Surface): String = "block_${surface.key}"
    private fun tabHiddenPrefKey(tab: NavTab): String = "hide_tab_${tab.key}"

    companion object {
        const val PREFS_NAME = "feurtok_prefs"
        const val DEFAULT_PAGE_BATCH_SIZE = 8
        const val MIN_PAGE_BATCH_SIZE = 4
        const val MAX_PAGE_BATCH_SIZE = 24
        val BATCH_SIZE_PRESETS = listOf(4, 8, 12, 16, 20)

        private const val KEY_FEED_LAYOUT = "feed_layout"
        private const val KEY_PAGE_BATCH_SIZE = "page_batch_size"
        private const val KEY_VIDEO_LINK_BEHAVIOR = "video_link_behavior"
        private const val KEY_LANDING_TAB = "landing_tab"
        private const val KEY_BLOCK_TELEMETRY = "block_telemetry"
        private const val KEY_GRAYSCALE = "display_grayscale"
        private const val KEY_FORCE_PURE_DARK = "display_pure_dark"
        private const val KEY_BACKGROUND_PLAYBACK = "playback_background"
        private const val KEY_AUTO_UPDATE_CHECK = "auto_update_check"
        private const val KEY_PERMANENT_LOCK = "permanent_lock"
        private const val KEY_FROZEN_SURFACES = "frozen_blocked_surfaces"
        private const val KEY_SEEN_ONBOARDING = "seen_onboarding"
    }
}
