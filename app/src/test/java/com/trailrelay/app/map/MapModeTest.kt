package com.trailrelay.app.map

import org.junit.Assert.*
import org.junit.Test

class MapModeTest {
    private var now = 0L
    private val timers = mutableListOf<Pair<Long, Runnable>>()
    private var warning: MapWarning? = null
    private val requests = MapModeRequests({ delay, task -> timers.add(now + delay to task) }) {
        warning = it
    }

    private fun advanceBy(ms: Long) {
        now += ms
        val due = timers.filter { it.first <= now }
        timers.removeAll(due)
        due.forEach { it.second.run() }
    }

    @Test fun stalledStyleCanRetryAtThirtySecondsAndIgnoreLateSuccess() {
        val first = requests.start(MapMode.AERIAL)!!
        advanceBy(29_999)
        assertNull(warning)
        assertNull(requests.retry())
        advanceBy(1)
        assertEquals(MapWarning.STALLED, warning)
        val retry = requests.retry()!!
        assertEquals(MapMode.AERIAL, retry.mode)
        advanceBy(30_000)
        assertFalse(first.styleLoaded(MapMode.AERIAL.styleUri))
        assertEquals(MapWarning.STALLED, warning)
        assertTrue(retry.styleLoaded(MapMode.AERIAL.styleUri))
        assertEquals(MapWarning.STALLED, warning)
        retry.tileLoaded("usgs-imagery")
        assertNull(warning)
    }

    @Test fun failedStyleAllowsOneFreshAttemptInTheChosenMode() {
        val first = requests.start(MapMode.TOPO)!!
        assertNull(requests.retry())
        first.styleFailed()
        assertEquals(MapWarning.STYLE, warning)

        val retry = requests.retry()!!
        assertEquals(MapMode.TOPO, retry.mode)
        assertNull(warning)
        assertNull(requests.retry())
        assertFalse(first.styleLoaded(MapMode.TOPO.styleUri))
        assertTrue(retry.styleLoaded(MapMode.TOPO.styleUri))
    }

    @Test fun loadingTheBundledStyleAloneDoesNotProveTilesAreAvailable() {
        val request = requests.start(MapMode.HYBRID)!!
        assertTrue(request.styleLoaded(MapMode.HYBRID.styleUri))
        advanceBy(30_000)
        assertEquals(MapWarning.STALLED, warning)
        assertEquals(MapMode.HYBRID, requests.retry()?.mode)
    }

    @Test fun hybridNeedsBothSourcesAndCanRecoverFromCachedTilesWithoutRetry() {
        val request = requests.start(MapMode.HYBRID)!!
        request.styleLoaded(MapMode.HYBRID.styleUri)
        request.tileLoaded("hybrid-aerial")
        request.tileLoaded("usgs-topo")
        advanceBy(30_000)
        assertEquals(MapWarning.STALLED, warning)
        request.tileLoaded("hybrid-aerial")
        assertEquals(MapWarning.STALLED, warning)
        request.tileLoaded("hybrid-topo")
        assertNull(warning)
        assertNull(requests.retry())
    }

    @Test fun isolatedTileFailuresStayQuietButAnUnavailableSourceCanRecover() {
        val request = requests.start(MapMode.HYBRID)!!
        request.styleLoaded(MapMode.HYBRID.styleUri)
        request.tileLoaded("hybrid-aerial")
        request.tileLoaded("hybrid-topo")
        repeat(3) { request.tileFailed("hybrid-topo", TileCoordinate(3, 1, 2)) }
        advanceBy(30_000)
        assertNull(warning)
        request.tileFailed("hybrid-topo", TileCoordinate(3, 2, 2))
        request.tileFailed("hybrid-topo", TileCoordinate(3, 3, 2))
        assertNull(warning)
        request.tileLoaded("hybrid-topo")
        request.tileFailed("hybrid-topo", TileCoordinate(3, 4, 2))
        assertNull(warning)
        request.tileFailed("hybrid-topo", TileCoordinate(3, 5, 2))
        request.tileFailed("hybrid-topo", TileCoordinate(3, 6, 2))
        assertEquals(MapWarning.SOURCE, warning)
        request.tileLoaded("hybrid-aerial")
        assertEquals(MapWarning.SOURCE, warning)
        request.tileLoaded("hybrid-topo")
        assertNull(warning)
    }

    @Test fun rapidModeSwitchRetiresOldTimersTilesAndErrorsEvenWhenReturningToAerial() {
        val first = requests.start(MapMode.AERIAL)!!
        first.styleLoaded(MapMode.AERIAL.styleUri)
        advanceBy(10_000)
        val hybrid = requests.start(MapMode.HYBRID)!!
        advanceBy(10_000)
        val latest = requests.start(MapMode.AERIAL)!!
        assertNull(requests.start(MapMode.AERIAL))
        hybrid.styleFailed()
        advanceBy(20_000)
        assertNull(warning)
        assertFalse(latest.styleLoaded(MapMode.HYBRID.styleUri))
        assertTrue(latest.styleLoaded(MapMode.AERIAL.styleUri))
        first.tileLoaded("usgs-imagery")
        advanceBy(10_000)
        assertEquals(MapWarning.STALLED, warning)
        first.tileLoaded("usgs-imagery")
        assertEquals(MapWarning.STALLED, warning)
        latest.tileLoaded("usgs-imagery")
        hybrid.styleFailed()
        repeat(3) { first.tileFailed("usgs-imagery", TileCoordinate(3, it, 0)) }
        assertNull(warning)
    }

    @Test fun rendererFailureCanRecoverButMapCompletionAloneCannotProveHybridCoverage() {
        val request = requests.start(MapMode.HYBRID)!!
        request.styleLoaded(MapMode.HYBRID.styleUri)
        request.tileLoaded("hybrid-aerial")
        advanceBy(30_000)
        request.mapFinished()
        assertEquals(MapWarning.STALLED, warning)
        request.tileLoaded("hybrid-topo")
        request.renderFailed()
        assertEquals(MapWarning.STYLE, warning)
        request.tileLoaded("hybrid-topo")
        assertEquals(MapWarning.STYLE, warning)
        request.mapFinished()
        assertNull(warning)
    }

    @Test fun sourceRetryDiscardsLateCacheHitsAndThePreviousDeadline() {
        val first = requests.start(MapMode.TOPO)!!
        first.styleLoaded(MapMode.TOPO.styleUri)
        advanceBy(20_000)
        repeat(3) { first.tileFailed("usgs-topo", TileCoordinate(4, it, 0)) }
        assertEquals(MapWarning.SOURCE, warning)
        val retry = requests.retry()!!
        assertEquals(MapMode.TOPO, retry.mode)
        retry.styleLoaded(MapMode.TOPO.styleUri)
        advanceBy(10_000)
        assertNull(warning)
        advanceBy(20_000)
        first.tileLoaded("usgs-topo")
        first.mapFinished()
        assertEquals(MapWarning.STALLED, warning)
        retry.tileLoaded("usgs-topo")
        first.renderFailed()
        assertNull(warning)
    }

    @Test fun recoveringOneHybridSourceLeavesTheOtherItsFullInitialLoadTime() {
        val request = requests.start(MapMode.HYBRID)!!
        request.styleLoaded(MapMode.HYBRID.styleUri)
        repeat(3) { request.tileFailed("hybrid-topo", TileCoordinate(3, it, 0)) }
        assertEquals(MapWarning.SOURCE, warning)
        request.tileLoaded("hybrid-topo")
        assertNull(warning)
        advanceBy(30_000)
        assertEquals(MapWarning.STALLED, warning)
        request.tileLoaded("hybrid-aerial")
        assertNull(warning)
    }

    @Test fun persistedIdsDefaultSafely() {
        assertEquals(MapMode.AERIAL, MapMode.fromId(null))
        assertEquals(MapMode.AERIAL, MapMode.fromId("unknown"))
        MapMode.entries.forEach { assertEquals(it, MapMode.fromId(it.id)) }
    }

    @Test fun onlyLatestStyleRequestIsCurrent() {
        val aerial = requests.start(MapMode.AERIAL)!!
        val hybrid = requests.start(MapMode.HYBRID)!!
        val topo = requests.start(MapMode.TOPO)!!
        assertFalse(aerial.styleLoaded(MapMode.AERIAL.styleUri))
        assertFalse(hybrid.styleLoaded(MapMode.HYBRID.styleUri))
        assertTrue(topo.styleLoaded(MapMode.TOPO.styleUri))
    }
}
