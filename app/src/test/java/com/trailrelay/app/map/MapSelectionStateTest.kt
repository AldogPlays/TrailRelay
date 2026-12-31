package com.trailrelay.app.map

import com.trailrelay.app.trails.GpxTrack
import com.trailrelay.app.trails.MapGeometry
import com.trailrelay.app.trails.RouteChipState
import com.trailrelay.app.trails.TrackPoint
import com.trailrelay.app.trails.community.CatalogEntry
import com.trailrelay.app.trails.community.toLocalTrail
import org.junit.Assert.*
import org.junit.Test

class MapSelectionStateTest {
    private val state = MapSelectionState()
    private val entry = CatalogEntry("a", "A", "https://example.org/a.gpx")
    private val remote = GpxTrack("Preview", null, listOf(listOf(TrackPoint(1.0, 2.0), TrackPoint(1.1, 2.1))))
    private val preview = MapGeometry(entry.toLocalTrail(remote, "", 0L), remote, RouteChipState.NOT_SAVED, entry)
    private val local = remote.copy(name = "Saved")
    private val saved = MapGeometry(entry.toLocalTrail(local, "a.gpx", 1L), local, RouteChipState.SAVED)

    @Test fun switchingOrClearingRetiresLatePreviewGeometryAndErrors() {
        val first = state.select(MapSelection.Preview("a"))
        val next = state.select(MapSelection.Saved(saved.trail.id))
        assertEquals(SelectionChange.FIT, state.loaded(next, saved))
        assertEquals(SelectionChange.NONE, state.loaded(first, preview))
        assertEquals(SelectionChange.NONE, state.failed(first, "Old error"))
        assertSame(local, state.track)
        assertNull(state.message)

        val second = state.select(MapSelection.Preview("a"))
        state.clear()
        assertEquals(SelectionChange.NONE, state.failed(second, "Offline"))
        assertEquals(SelectionChange.NONE, state.loaded(second, preview))
        assertTrue(state.isBrowsing)
        assertNull(state.track)
        assertNull(state.message)
    }

    @Test fun selectionReplacesPreviousRouteAndClearsToBrowse() {
        assertTrue(state.isBrowsing)
        state.select(MapSelection.Saved("local-a"))
        assertEquals(MapSelection.Saved("local-a"), state.selection)
        state.select(MapSelection.Saved("local-b"))
        assertEquals(MapSelection.Saved("local-b"), state.selection)
        state.clear()
        assertTrue(state.isBrowsing)
        assertNull(state.selection)
    }

    @Test fun promotionAfterPreviewSuccessOrFailureClearsErrorsWithoutRefitting() {
        for (success in listOf(true, false)) {
            val request = state.select(MapSelection.Preview("a"))
            if (success) state.loaded(request, preview) else state.failed(request, "Offline")
            assertEquals(MapSelection.Preview("a"), state.selection)
            assertEquals(SelectionChange.SHOW, state.libraryGeometry(request, saved))
            assertEquals(MapSelection.Saved(saved.trail.id), state.selection)
            assertSame(local, state.track)
            assertNull(state.message)
        }
    }

    @Test fun usableSavedTrackSupersedesPendingPreviewAndRetiresAllItsCallbacks() {
        val request = state.select(MapSelection.Preview("a"), fit = false)
        val damaged = saved.copy(track = null, routeStatus = RouteChipState.NEEDS_REPAIR)
        assertEquals(SelectionChange.NONE, state.libraryGeometry(request, damaged))
        assertTrue(state.busy)
        assertNull(state.track)
        assertEquals(SelectionChange.SHOW, state.libraryGeometry(request, saved))
        assertEquals(MapSelection.Saved(saved.trail.id), state.selection)
        assertFalse(state.busy)
        assertEquals(SelectionChange.NONE, state.previewInfo(request, damaged.trail, entry))
        assertEquals(SelectionChange.NONE, state.failed(request, "Late error"))
        assertEquals(SelectionChange.NONE, state.loaded(request, preview))
        assertSame(local, state.track)
        assertNull(state.message)
        assertEquals(RouteChipState.SAVED, state.status)
    }

    @Test fun initialSelectionFitsTheLocalTrackWhicheverReadWins() {
        val request = state.select(MapSelection.Preview("a"))
        assertEquals(SelectionChange.FIT, state.libraryGeometry(request, saved))
        assertEquals(SelectionChange.NONE, state.loaded(request, saved))
        val again = state.select(MapSelection.Preview("a"))
        assertEquals(SelectionChange.FIT, state.loaded(again, saved))
        assertEquals(SelectionChange.NONE, state.libraryGeometry(again, saved))
    }

    private fun startSave(): MapSelectionState.Save {
        val request = state.select(MapSelection.Preview("a"))
        state.loaded(request, preview)
        return checkNotNull(state.startSave())
    }

    @Test fun saveAfterSwitchOrClearConfirmsAndRefreshesBrowseWithoutChangingFocus() {
        val save = startSave()
        assertNull(state.startSave())
        val other = state.select(MapSelection.Preview("b"))
        val completed = state.saveWritten(save, saved)
        assertTrue(completed.confirmSave)
        assertEquals(SelectionChange.NONE, completed.change)
        assertEquals(MapSelection.Preview("b"), state.selection)
        assertSame(other, state.current)
        assertTrue(state.busy)
        assertNull(state.track)

        val another = startSave()
        state.clear()
        assertEquals(SaveOutcome(SelectionChange.NONE, true), state.saveWritten(another, saved))
        assertTrue(state.isBrowsing)
        assertNull(state.track)
    }

    @Test fun failedSaveOnlyShowsRetryOnItsOwnPreviewAndNeverConfirmsSuccess() {
        val old = startSave()
        val latest = startSave()
        assertEquals(SaveOutcome(SelectionChange.NONE, false), state.saveFailed(old, "Old failure"))
        assertNull(state.message)
        assertTrue(state.busy)
        assertEquals(SaveOutcome(SelectionChange.RENDER, false), state.saveFailed(latest, "Offline"))
        assertEquals("Offline", state.message)
        assertSame(remote, state.track)
        assertFalse(state.busy)
        assertEquals(MapSelection.Preview("a"), state.selection)
        val retry = checkNotNull(state.startSave())
        assertEquals(SaveOutcome(SelectionChange.SHOW, true), state.saveWritten(retry, saved))
        assertEquals(MapSelection.Saved(saved.trail.id), state.selection)
        assertSame(local, state.track)
        assertNull(state.message)
        assertEquals(SelectionChange.NONE, state.saveFailed(retry, "Too late").change)
    }

    @Test fun onlyRemovalOfTheSelectedRouteReturnsToBrowseAndRetiresOlderReads() {
        val first = state.select(MapSelection.Saved(saved.trail.id))
        state.loaded(first, saved)
        // Package changes leave the Saved Trail in the library.
        assertEquals(SelectionChange.NONE, state.libraryIds(first, setOf(saved.trail.id)))
        assertSame(local, state.track)
        assertEquals(SelectionChange.CLEAR, state.libraryIds(first, emptySet()))
        assertTrue(state.isBrowsing)
        assertNull(state.track)
        assertEquals(SelectionChange.NONE, state.libraryGeometry(first, saved))
        val reopened = state.select(MapSelection.Saved(saved.trail.id))
        assertEquals(SelectionChange.NONE, state.libraryIds(first, emptySet()))
        assertEquals(SelectionChange.CLEAR, state.libraryIds(reopened, emptySet()))
        assertEquals(SelectionChange.NONE, state.loaded(reopened, saved))
        assertEquals(SelectionChange.NONE, state.failed(reopened, "Late"))
        assertTrue(state.isBrowsing)
    }

    @Test fun removedDamagedRouteKeepsPreviewAndAnOldLibraryReadCannotClearANewSave() {
        val request = state.select(MapSelection.Preview("a"))
        state.loaded(request, preview.copy(routeStatus = RouteChipState.NEEDS_REPAIR))
        assertEquals(SelectionChange.RENDER, state.libraryIds(request, emptySet()))
        assertSame(remote, state.track)
        assertEquals(RouteChipState.NOT_SAVED, state.status)
        val save = checkNotNull(state.startSave())
        assertFalse(save.repair)
        state.saveWritten(save, saved)
        assertEquals(SelectionChange.NONE, state.libraryIds(save.request, emptySet()))
        assertSame(local, state.track)
    }

    @Test fun promotionBeforeSaveCompletionRetainsSavedTrackAndOnlyConfirmsTheWriteOnce() {
        val save = startSave()
        assertEquals(SelectionChange.SHOW, state.libraryGeometry(save.request, saved))
        val late = saved.copy(track = remote)
        assertEquals(SaveOutcome(SelectionChange.NONE, true), state.saveWritten(save, late))
        assertSame(local, state.track)
        assertFalse(state.saveWritten(save, late).confirmSave)
        assertNull(state.message)
    }

    @Test fun lateRemoteGeometryCannotRestoreRepairAfterRemoval() {
        for (removalFirst in listOf(false, true)) {
            val request = state.select(MapSelection.Preview("a"))
            if (removalFirst) state.libraryIds(request, emptySet())
            state.previewInfo(request, saved.trail, entry)
            if (!removalFirst) state.libraryIds(request, emptySet())
            state.loaded(request, preview.copy(routeStatus = RouteChipState.NEEDS_REPAIR))
            assertEquals(RouteChipState.NOT_SAVED, state.status)
            assertSame(remote, state.track)
            assertFalse(checkNotNull(state.startSave()).repair)
        }
    }

    @Test fun unreadableSaveCannotConfirmSuccessOrReplaceThePreview() {
        val save = startSave()
        val damaged = saved.copy(track = null, routeStatus = RouteChipState.NEEDS_REPAIR)
        val outcome = state.saveWritten(save, damaged)
        assertFalse(outcome.confirmSave)
        assertTrue(outcome.refreshLibrary)
        assertSame(remote, state.track)
        assertEquals(MapSelection.Preview("a"), state.selection)
        assertEquals(RouteChipState.NEEDS_REPAIR, state.status)
        assertFalse(state.busy)
        assertTrue(checkNotNull(state.startSave()).repair)
    }
}
