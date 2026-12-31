package com.trailrelay.app.offline

import com.trailrelay.app.map.MapMode
import org.junit.Assert.*
import org.junit.Test

class OfflineLibraryStateTest {
    @Test fun removingARouteOnlyBlocksCreationAndKeepsPackagesInOtherModesActionable() {
        val attempts = OfflineAttempts()
        val aerial = OfflineKey("community:ridge", MapMode.AERIAL)
        val topo = aerial.copy(mode = MapMode.TOPO)
        val saved = RegionProgress(recognized = true)
        val paused = RegionProgress(recognized = true)
        saved.report(active = false, complete = true)
        paused.report(active = false)
        assertEquals(OfflineAction.MANAGE, attempts.decision(aerial, false, region = saved).action)
        assertEquals(OfflineAction.RESUME, attempts.decision(topo, false, region = paused).action)
        assertTrue(saved.beginRemoval())
        assertNull(attempts.decision(aerial, false).action)
        assertEquals(OfflineAction.RESUME, attempts.decision(topo, false, region = paused).action)
    }

    @Test fun queuedObserverErrorsCannotStopANewerActivation() {
        val region = RegionProgress(recognized = true)
        val original = region.observerGeneration
        region.report(active = true)
        assertTrue(region.acceptsObserver(original))
        region.begin(OfflineAction.PAUSE)
        assertFalse(region.acceptsObserver(original))
        region.report(active = false, readRevision = region.revision)
        region.begin(OfflineAction.RESUME)
        assertFalse(region.acceptsObserver(original))
        val resumed = region.observerGeneration
        assertTrue(region.acceptsObserver(resumed))
        region.report(active = true)
        assertTrue(region.acceptsObserver(resumed))
        region.fail("Connection lost")
        assertFalse(region.acceptsObserver(resumed))
    }

    @Test fun freshReadsCanCorrectCompletedCoverageAndRecoverFromAStatusReadFailure() {
        val region = RegionProgress(recognized = true)
        region.report(active = false, complete = true)
        region.report(active = false)
        assertEquals(OfflineOperationState.COMPLETE, region.decision.state)
        region.report(active = false, readRevision = region.revision)
        assertEquals(OfflineAction.RESUME, region.decision.action)
        region.fail("Cannot read progress", readFailure = true)
        region.report(active = false, readRevision = region.revision)
        assertEquals(OfflineOperationState.PAUSED, region.decision.state)
        assertNull(region.decision.error)
        region.fail("Network lost")
        assertTrue(region.report(active = false, readRevision = region.revision))
        assertEquals("Network lost", region.decision.error)
    }

    @Test fun failedRefreshKeepsKnownPackageProgressAndControlsWithoutAllowingNewDownloads() {
        val attempts = OfflineAttempts()
        val key = OfflineKey("ridge", MapMode.AERIAL)
        val region = RegionProgress(recognized = true)
        region.report(active = true)
        fun current() = attempts.decision(key, true, loadError = "Read error", region = region)
        assertEquals(OfflineOperationState.DOWNLOADING, current().state)
        assertEquals(OfflineAction.PAUSE, current().action)
        assertEquals("Read error", current().error)
        assertFalse(current().canRemove)
        region.begin(OfflineAction.PAUSE)
        assertEquals(OfflineOperationState.PAUSING, current().state)
        assertNull(current().action)
        region.report(active = false)
        assertEquals(OfflineAction.RESUME, current().action)
    }

    @Test fun timeoutsOnlyFailTheStillPendingRequest() {
        val region = RegionProgress(recognized = true)
        region.report(active = false)
        region.begin(OfflineAction.RESUME)
        val resume = region.revision
        region.report(active = true)
        region.begin(OfflineAction.PAUSE)
        assertFalse(region.awaitingConfirmation(resume))
        assertTrue(region.awaitingConfirmation(region.revision))
        region.fail("Timed out")
        assertFalse(region.awaitingConfirmation(region.revision))
        assertEquals(OfflineAction.RESUME, region.decision.action)
        assertFalse(region.begin(OfflineAction.PAUSE))
    }

    @Test fun unknownRegionCanBeStoppedAndRemovedButNeverResumedOrManagedAsSaved() {
        val region = RegionProgress(recognized = false)
        region.report(active = true)
        assertTrue(region.begin(OfflineAction.PAUSE))
        region.report(active = false)
        assertNull(region.decision.action)
        assertTrue(region.decision.canRemove)
        region.fail("Error")
        assertNull(region.decision.action)
        region.report(active = false, complete = true)
        assertNull(region.decision.action)
        assertTrue(region.beginRemoval())
    }

    @Test fun removingACompletePackageBlocksUpdatesAndKeepsManagementOnFailure() {
        val region = RegionProgress(recognized = true)
        region.report(active = true, complete = true)
        assertEquals(OfflineAction.MANAGE, region.decision.action)
        assertTrue(region.beginRemoval())
        region.report(active = true)
        assertFalse(region.beginRemoval())
        assertEquals(OfflineDecision(OfflineOperationState.DELETING), region.decision)
        region.fail("Remove failed")
        assertEquals(OfflineOperationState.COMPLETE, region.decision.state)
        assertEquals("Remove failed", region.decision.error)
        assertTrue(region.decision.canRemove)
        assertTrue(region.beginRemoval())
    }

    @Test fun creationBecomesResumableOnlyAfterAPackageExistsAndActivationFails() {
        val attempts = OfflineAttempts()
        val key = OfflineKey("lake", MapMode.HYBRID)
        attempts.begin(key)
        val region = RegionProgress(recognized = true)
        attempts.created(key, region)
        fun current() = attempts.decision(key, routeAvailable = false, region = region)
        region.report(active = false)
        assertEquals(OfflineDecision(OfflineOperationState.PREPARING), current())
        region.fail("Activation timed out")
        region.report(active = true)
        assertEquals(OfflineAction.RESUME, current().action)
        assertEquals("Activation timed out", current().error)
        region.begin(OfflineAction.RESUME)
        region.fail("Interrupted")
        assertEquals(OfflineAction.RESUME, current().action)
        region.begin(OfflineAction.RESUME)
        region.report(active = true)
        region.begin(OfflineAction.PAUSE)
        region.fail("Failed to pause")
        assertEquals(OfflineAction.RESUME, current().action)
    }

    @Test fun pauseAndResumeWaitForMatchingNativeConfirmation() {
        val region = RegionProgress(recognized = true)
        assertEquals(OfflineDecision(OfflineOperationState.CHECKING), region.decision)
        region.report(active = true)
        assertEquals(OfflineAction.PAUSE, region.decision.action)
        val oldRead = region.revision
        assertTrue(region.begin(OfflineAction.PAUSE))
        assertFalse(region.begin(OfflineAction.PAUSE))
        region.report(active = true)
        assertEquals(OfflineDecision(OfflineOperationState.PAUSING), region.decision)
        region.report(active = false)
        region.report(active = true, readRevision = oldRead)
        region.report(active = true)
        assertEquals(OfflineAction.RESUME, region.decision.action)
        assertTrue(region.begin(OfflineAction.RESUME))
        region.report(active = false)
        assertEquals(OfflineDecision(OfflineOperationState.RESUMING), region.decision)
        region.report(active = true)
        region.report(active = false)
        assertEquals(OfflineOperationState.DOWNLOADING, region.decision.state)
        assertEquals(OfflineAction.PAUSE, region.decision.action)
    }

    @Test fun preparingAndUnreadableLibrariesNeverOfferAnotherCreation() {
        val attempts = OfflineAttempts()
        val key = OfflineKey("ridge", MapMode.AERIAL)
        assertEquals(OfflineDecision(OfflineOperationState.CHECKING), attempts.decision(key, true, loaded = false))
        assertEquals(OfflineDecision(OfflineOperationState.UNAVAILABLE, OfflineAction.MANAGE, "Read error"),
            attempts.decision(key, true, loadError = "Read error"))
        attempts.begin(key)
        assertEquals(OfflineDecision(OfflineOperationState.PREPARING), attempts.decision(key, true))
        attempts.fail(key, "Failed")
        attempts.begin(key)
        assertEquals(OfflineDecision(OfflineOperationState.PREPARING), attempts.decision(key, true))
    }

    @Test fun failedCreationOffersRetryOnlyForItsTrailAndMapMode() {
        val attempts = OfflineAttempts()
        val aerial = OfflineKey("ridge", MapMode.AERIAL)
        assertEquals(OfflineAction.DOWNLOAD, attempts.decision(aerial, routeAvailable = true).action)
        attempts.begin(aerial)
        attempts.fail(aerial, "No space")
        val failed = attempts.decision(aerial, routeAvailable = true)
        assertEquals(OfflineOperationState.FAILED, failed.state)
        assertEquals(OfflineAction.RETRY, failed.action)
        assertEquals("No space", failed.error)
        assertNull(attempts.decision(aerial, routeAvailable = false).action)
        assertEquals(OfflineAction.DOWNLOAD, attempts.decision(aerial.copy(mode = MapMode.TOPO), true).action)
        assertEquals(OfflineAction.DOWNLOAD, attempts.decision(aerial.copy(trailId = "lake"), true).action)
    }

    @Test fun reconciliationKeepsOrphansAndDropsOnlyMissingRegionReferences() {
        assertFalse(isOrphanedOffline(true, "trail", setOf("trail")))
        assertTrue(isOrphanedOffline(true, "missing", setOf("trail")))
        assertTrue(isOrphanedOffline(false, null, setOf("trail")))
        assertEquals(setOf(1L), staleRegionIds(setOf(1L, 2L), setOf(2L, 3L)))
    }
}
