package com.trailrelay.app.trails

import org.junit.Assert.*
import org.junit.Test

class TrailDetailActionsTest {
    @Test fun remoteCommunityOnlyOffersDownload() {
        assertEquals(TrailDetailActions(true, false), trailDetailActions(false, false))
        assertEquals(TrailDetailActions(false, false), trailDetailActions(false, true))
    }

    @Test fun localTrailOpensMap() {
        assertEquals(TrailDetailActions(false, true), trailDetailActions(true, false))
    }
}
