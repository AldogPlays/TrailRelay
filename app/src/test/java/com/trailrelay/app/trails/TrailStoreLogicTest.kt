package com.trailrelay.app.trails

import com.trailrelay.app.trails.community.CatalogEntry
import com.trailrelay.app.trails.community.communityTrailId
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TrailStoreLogicTest {
    @get:Rule val files = TemporaryFolder()
    private val community = Trail(communityTrailId("a"), "A", null, TrailSource.COMMUNITY, "trail.gpx",
        100.0, 1.0, 2.0, 1.1, 2.1, 1L, "a")
    private val validGpx = """<gpx><trk><trkseg><trkpt lat="1" lon="2"/><trkpt lat="1.1" lon="2.1"/></trkseg></trk></gpx>"""

    @Test fun validSavedCommunityGpxIsUsedWithoutDownload() {
        val file = files.newFile(community.gpxLocalPath).apply { writeText(validGpx) }
        val local = readUsableGpx(file)
        assertNotNull(local)
        assertSame(community, saveCommunityRoute(files.root, entry, community, repair = false,
            fetch = { error("Valid saved route must not fetch") }) { error("Unexpected overwrite") })
    }

    @Test fun onlyExplicitRepairCanReplaceMissingOrInvalidCommunityRoute() {
        val file = files.root.resolve(community.gpxLocalPath)
        var fetches = 0
        for (bytes in listOf(null, "<gpx/>")) {
            if (bytes != null) file.writeText(bytes)
            assertThrows(IllegalStateException::class.java) {
                saveCommunityRoute(files.root, entry, community, repair = false,
                    fetch = { fetches++ }) { error("Unexpected overwrite") }
            }
            assertEquals(0, fetches)
        }
    }

    private val entry = CatalogEntry("a", "A", "https://example.org/a.gpx")

    @Test fun failedRepairKeepsTheSavedTrailAndOriginalUntilAValidReplacementCommits() {
        val original = files.newFile(community.gpxLocalPath).apply { writeText("damaged") }
        var saved = community
        var fetches = 0
        fun repair(bytes: String, failCommit: Boolean = false) =
            saveCommunityRoute(files.root, entry, saved, repair = true, fetch = {
                fetches++
                it.write(bytes.toByteArray())
            }) { replacement ->
                if (failCommit) error("Index write failed")
                saved = replacement
            }

        assertThrows(java.io.IOException::class.java) {
            saveCommunityRoute(files.root, entry, saved, repair = true, fetch = {
                it.write(1)
                throw java.io.IOException("Interrupted download")
            }) { error("Partial download published") }
        }
        assertThrows(GpxException::class.java) { repair("<gpx/>") }
        assertThrows(IllegalStateException::class.java) { repair(validGpx, failCommit = true) }
        assertEquals(community, saved)
        assertEquals("damaged", original.readText())
        assertTrue(files.root.resolve("trails").listFiles().orEmpty().isEmpty())

        val restored = repair(validGpx)
        assertEquals(community.id, restored.id)
        assertEquals(community.remoteId, restored.remoteId)
        assertEquals(restored, saved)
        assertNotNull(readUsableGpx(files.root.resolve(saved.gpxLocalPath)))
        assertFalse(original.exists())
        assertEquals(3, fetches)
        assertEquals(restored, repair(validGpx))
        assertEquals(3, fetches)
    }

    @Test fun reimportRequiresTheOriginalDocumentAndRestoresTheSameSavedTrail() {
        var saved: Trail? = null
        fun import(bytes: String, expectedId: String? = null) = importRoute(
            files.root, expectedId, { bytes.byteInputStream() }, { "Imported" },
            lookup = { id -> saved?.takeIf { it.id == id } },
            insert = { check(saved == null); saved = it },
        )
        val imported = import(validGpx)
        val original = files.root.resolve(imported.gpxLocalPath)
        original.writeText("damaged")
        assertThrows(GpxException::class.java) { import(validGpx + " ", imported.id) }
        assertThrows(GpxException::class.java) { import(validGpx) }
        assertEquals("damaged", original.readText())
        assertTrue(original.delete())
        assertEquals(imported, import(validGpx, imported.id))
        assertEquals(validGpx, original.readText())
        assertEquals(imported, saved)
    }

    @Test fun routeRemovalDistinguishesPartialAndCompleteCleanup() {
        assertEquals(RouteRemovalResult.FAILED, routeRemovalResult(false, false))
        val file = files.newFile("route.gpx")
        assertEquals(RouteRemovalResult.COMPLETE, routeRemovalResult(true, removeStoredRouteFile(file)))
        assertFalse(file.exists())
        assertTrue(removeStoredRouteFile(file)) // A retry after completed cleanup is harmless.

        val nonEmptyDirectory = files.newFolder("unremovable")
        nonEmptyDirectory.resolve("child").writeText("data")
        assertEquals(RouteRemovalResult.FILE_CLEANUP_FAILED,
            routeRemovalResult(true, removeStoredRouteFile(nonEmptyDirectory)))
    }
}
