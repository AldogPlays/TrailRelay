package com.trailrelay.app.trails

import org.junit.Assert.*
import org.junit.Test

class TrailDetailActionsTest {
    @Test fun unsavedCommunityTrailOffersDownloadAndPreview() {
        assertEquals(TrailDetailActions(RouteAction.DOWNLOAD, preview = true),
            trailDetailActions(null, usable = false, hasEntry = true))
    }

    @Test fun usableSavedTrailOpensWithoutCatalog() {
        for (source in TrailSource.entries) {
            assertEquals(TrailDetailActions(RouteAction.OPEN_MAP, preview = false),
                trailDetailActions(source, usable = true, hasEntry = false))
        }
    }

    @Test fun damagedCommunityTrailRequiresCatalogForRepairAndPreview() {
        assertEquals(TrailDetailActions(RouteAction.REPAIR, preview = true),
            trailDetailActions(TrailSource.COMMUNITY, usable = false, hasEntry = true))
        assertEquals(TrailDetailActions(null, preview = false),
            trailDetailActions(TrailSource.COMMUNITY, usable = false, hasEntry = false))
    }

    @Test fun damagedImportOnlyOffersReimport() {
        assertEquals(TrailDetailActions(RouteAction.REIMPORT, preview = false),
            trailDetailActions(TrailSource.IMPORTED, usable = false, hasEntry = true))
    }
}
