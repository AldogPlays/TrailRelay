package com.trailrelay.app.trails.community

import com.trailrelay.app.trails.DerivedRouteCache
import com.trailrelay.app.trails.GpxTrack
import com.trailrelay.app.trails.RouteChipState
import com.trailrelay.app.trails.SavedGeometryCache
import com.trailrelay.app.trails.TrackPoint
import com.trailrelay.app.trails.Trail
import com.trailrelay.app.trails.TrailSource
import com.trailrelay.app.trails.openSaved
import com.trailrelay.app.trails.resolveMapGeometry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CommunityRouteLogicTest {
    private val localTrack = GpxTrack("Local", null, listOf(listOf(TrackPoint(1.0, 2.0), TrackPoint(1.1, 2.1))))
    private val remoteTrack = GpxTrack("Remote", null, listOf(listOf(TrackPoint(3.0, 4.0), TrackPoint(3.1, 4.1))))
    private val trail = Trail(communityTrailId("a"), "A", null, TrailSource.COMMUNITY, "a.gpx",
        100.0, 1.0, 2.0, 1.1, 2.1, 1L, "a")

    @get:Rule val files = TemporaryFolder()
    private val gpx = """<gpx><trk><name>Local</name><trkseg><trkpt lat="1" lon="2"/><trkpt lat="1.1" lon="2.1"/></trkseg></trk></gpx>"""

    @Test fun previewOpensSavedTrailBeforeCatalogLookupAndRebuildsBrokenCache() {
        files.newFile(trail.gpxLocalPath).writeText(gpx)
        val disk = DerivedRouteCache(files.root)
        disk.write(trail, localTrack)
        disk.entry(trail.id).writeText("truncated")
        var fetches = 0
        SavedGeometryCache(files.root, disk).use { cache ->
            val result = resolveMapGeometry(trail, cache, { error("No cached catalog") }) {
                fetches++
                remoteTrack
            }
            assertEquals(trail, result.trail)
            assertEquals(localTrack, result.track)
        }
        assertEquals(0, fetches)
        assertEquals(localTrack, disk.load(trail) { error("Cache was not rebuilt") })
    }

    private val entry = CatalogEntry("a", "A", "https://example.org/a.gpx")

    @Test fun openingDamagedSavedTrailNeedsRepairWithoutRequestingAPreview() {
        val file = files.root.resolve(trail.gpxLocalPath)
        SavedGeometryCache(files.root, DerivedRouteCache(files.root)).use { cache ->
            for (bytes in listOf(null, "<gpx/>")) {
                if (bytes != null) file.writeText(bytes)
                val result = cache.openSaved(trail).get()
                assertEquals(trail, result.trail)
                assertNull(result.track)
                assertEquals(RouteChipState.NEEDS_REPAIR, result.routeStatus)
            }
        }
    }

    @Test fun requestedPreviewOfDamagedSavedTrailLeavesOriginalAndNeedsRepairIntact() {
        val original = files.newFile(trail.gpxLocalPath).apply { writeText("<gpx/>") }
        var fetches = 0
        SavedGeometryCache(files.root).use { cache ->
            val result = resolveMapGeometry(trail, cache, { entry }) { fetches++; remoteTrack }
            assertEquals(RouteChipState.NEEDS_REPAIR, result.routeStatus)
            assertEquals(remoteTrack, result.track)
            assertEquals(trail.id, result.trail.id)
            assertEquals(entry, result.preview)
            assertEquals(1, fetches)
            assertEquals("<gpx/>", original.readText())
        }
    }

    @Test fun missingCatalogGivesRefreshGuidanceWithoutFetchingOrCreatingARouteFile() {
        var fetches = 0
        SavedGeometryCache(files.root).use { cache ->
            val failure = assertThrows(IllegalStateException::class.java) {
                resolveMapGeometry(trail, cache, { null }) { fetches++; remoteTrack }
            }
            assertTrue(failure.message.orEmpty().contains("Open Community to refresh"))
        }
        assertEquals(0, fetches)
        assertFalse(files.root.resolve(trail.gpxLocalPath).exists())
    }

    @Test fun unsavedCommunityRouteUsesPreviewFetch() {
        SavedGeometryCache(files.root).use { cache ->
            val result = resolveMapGeometry(null, cache, { entry }) { remoteTrack }
            assertEquals(remoteTrack, result.track)
            assertEquals(RouteChipState.NOT_SAVED, result.routeStatus)
        }
    }

    @Test fun importedRouteUsesLocalGeometryAndNeverFallsBackToCommunity() {
        val imported = trail.copy(source = TrailSource.IMPORTED, remoteId = null)
        val original = files.newFile(imported.gpxLocalPath).apply { writeText(gpx) }
        var fetches = 0
        SavedGeometryCache(files.root).use { cache ->
            fun open() = resolveMapGeometry(imported, cache, { entry }) { fetches++; remoteTrack }
            assertEquals(localTrack, open().track)
            assertTrue(original.delete())
            assertEquals(RouteChipState.NEEDS_REPAIR, open().routeStatus)
            assertEquals(0, fetches)
        }
    }
}
