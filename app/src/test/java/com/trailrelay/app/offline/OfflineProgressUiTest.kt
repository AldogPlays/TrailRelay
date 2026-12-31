package com.trailrelay.app.offline

import com.trailrelay.app.R
import com.trailrelay.app.map.MapMode
import org.junit.Assert.*
import org.junit.Test

class OfflineProgressUiTest {
    @Test fun buttonReflectsTheCurrentPackageAndPendingOperation() {
        val key = OfflineKey("ridge", MapMode.AERIAL)
        val attempts = OfflineAttempts()
        val region = RegionProgress(recognized = true)
        assertEquals(R.string.download_offline_map, attempts.decision(key, true).buttonLabel())
        attempts.begin(key)
        assertEquals(R.string.offline_preparing, attempts.decision(key, true).buttonLabel())
        attempts.fail(key, "Failed to create")
        assertEquals(R.string.retry_offline, attempts.decision(key, true).buttonLabel())
        attempts.begin(key)
        attempts.created(key, region)
        region.report(active = true)
        assertEquals(R.string.pause_offline, region.decision.buttonLabel())
        region.begin(OfflineAction.PAUSE)
        assertEquals(R.string.offline_pausing, region.decision.buttonLabel())
        region.report(active = false)
        assertEquals(R.string.resume_offline, region.decision.buttonLabel())
        region.begin(OfflineAction.RESUME)
        assertEquals(R.string.offline_resuming, region.decision.buttonLabel())
        region.report(active = true, complete = true)
        assertEquals(R.string.manage_offline, region.decision.buttonLabel())
        region.beginRemoval()
        assertEquals(R.string.offline_removing, region.decision.buttonLabel())
        assertEquals(R.string.download_offline_map, attempts.decision(key, true, region = null).buttonLabel())
    }

    @Test fun percentageRequiresPreciseTotal() {
        assertNull(preciseOfflinePercent(50, 100, false))
        assertNull(preciseOfflinePercent(50, 0, true))
        assertEquals(50, preciseOfflinePercent(50, 100, true))
        assertEquals(100, preciseOfflinePercent(150, 100, true))
    }
}
