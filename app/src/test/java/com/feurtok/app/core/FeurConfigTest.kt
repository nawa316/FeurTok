package com.feurtok.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InMemoryStore : KeyValueStore {
    private val map = mutableMapOf<String, Any?>()

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        (map[key] as? Boolean) ?: defaultValue

    override fun putBoolean(key: String, value: Boolean) {
        map[key] = value
    }

    override fun getInt(key: String, defaultValue: Int): Int =
        (map[key] as? Int) ?: defaultValue

    override fun putInt(key: String, value: Int) {
        map[key] = value
    }

    override fun getLong(key: String, defaultValue: Long): Long =
        (map[key] as? Long) ?: defaultValue

    override fun putLong(key: String, value: Long) {
        map[key] = value
    }

    override fun getString(key: String, defaultValue: String?): String? =
        (map[key] as? String) ?: defaultValue

    override fun putString(key: String, value: String?) {
        map[key] = value
    }

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defaultValue: Set<String>): Set<String> =
        (map[key] as? Set<String>)?.toSet() ?: defaultValue

    override fun putStringSet(key: String, value: Set<String>) {
        map[key] = value.toSet()
    }
}

class FeurConfigTest {

    @Test
    fun defaultsEnableYouTubeStyleFypAndBlockInfiniteScroll() {
        val config = FeurConfig(InMemoryStore())
        val snap = config.snapshot()

        assertTrue(Surface.INFINITE_SCROLL in snap.blockedSurfaces)
        assertTrue(Surface.AUTO_ADVANCE in snap.blockedSurfaces)
        assertTrue(Surface.LIVE in snap.blockedSurfaces)
        assertTrue(Surface.SHOP in snap.blockedSurfaces)
        assertTrue(Surface.ADS in snap.blockedSurfaces)
        assertFalse(Surface.FYP_FEED in snap.blockedSurfaces)
        assertFalse(Surface.RELATED_VIDEOS in snap.blockedSurfaces)
        assertFalse(Surface.COMMENTS in snap.blockedSurfaces)
        assertFalse(Surface.VANITY_COUNTS in snap.blockedSurfaces)

        assertEquals(NavTab.FYP, snap.effectiveLandingTab())
        assertEquals(FeedLayout.GRID_2COL, snap.feedLayout)
        assertEquals(8, snap.pageBatchSize)
        assertEquals(listOf(4, 8, 12, 16, 20), FeurConfig.BATCH_SIZE_PRESETS)
        assertEquals(VideoLinkBehavior.WATCH_VIEW, snap.videoLinkBehavior)
        assertTrue(snap.blockTelemetry)
        assertTrue(snap.forcePureDark)
        assertFalse(snap.permanentLock)
    }

    @Test
    fun strictFypBlockRedirectsLandingToFollowing() {
        val config = FeurConfig(InMemoryStore())
        config.setBlocked(Surface.FYP_FEED, true)
        assertEquals(NavTab.FOLLOWING, config.snapshot().effectiveLandingTab())
    }

    @Test
    fun pageBatchSizeClampsToSafeBounds() {
        val config = FeurConfig(InMemoryStore())
        config.setPageBatchSize(2)
        assertEquals(FeurConfig.MIN_PAGE_BATCH_SIZE, config.snapshot().pageBatchSize)

        config.setPageBatchSize(99)
        assertEquals(FeurConfig.MAX_PAGE_BATCH_SIZE, config.snapshot().pageBatchSize)

        config.setPageBatchSize(4)
        assertEquals(4, config.snapshot().pageBatchSize)

        config.setPageBatchSize(16)
        assertEquals(16, config.snapshot().pageBatchSize)
    }

    @Test
    fun permanentLockFreezesBlockedSurfacesPerSessionSnapshot() {
        val config = FeurConfig(InMemoryStore())
        config.enablePermanentLock()

        // Already-blocked surface cannot be turned off.
        assertFalse(config.setBlocked(Surface.INFINITE_SCROLL, false))
        assertTrue(config.isBlocked(Surface.INFINITE_SCROLL))

        // Comments was NOT blocked when lock was enabled, so toggling ON then OFF
        // before commitSettingsSession is allowed.
        assertTrue(config.setBlocked(Surface.COMMENTS, true))
        assertTrue(config.setBlocked(Surface.COMMENTS, false))

        // Turning it ON and committing freezes it permanently.
        assertTrue(config.setBlocked(Surface.COMMENTS, true))
        config.commitSettingsSession()
        assertFalse(config.setBlocked(Surface.COMMENTS, false))

        // Telemetry and layout preferences stay reversible under Permanent Lock.
        config.setBlockTelemetry(false)
        config.setFeedLayout(FeedLayout.LIST_1COL)
        assertFalse(config.snapshot().blockTelemetry)
        assertEquals(FeedLayout.LIST_1COL, config.snapshot().feedLayout)
    }

    @Test
    fun navigationBarAlwaysKeepsAtLeastOneVisibleTab() {
        val config = FeurConfig(InMemoryStore())
        assertTrue(config.setTabHidden(NavTab.PROFILE, true))
        assertTrue(config.setTabHidden(NavTab.SEARCH, true))
        assertTrue(config.setTabHidden(NavTab.FOLLOWING, true))
        assertFalse(config.setTabHidden(NavTab.FYP, true))
        assertEquals(listOf(NavTab.FYP), config.snapshot().visibleTabs())
    }
}
