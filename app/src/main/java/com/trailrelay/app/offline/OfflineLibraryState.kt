package com.trailrelay.app.offline

import com.trailrelay.app.map.MapMode

internal data class OfflineKey(val trailId: String, val mode: MapMode)
internal enum class OfflineAction { DOWNLOAD, RETRY, PAUSE, RESUME, MANAGE }
internal data class OfflineDecision(
    val state: OfflineOperationState,
    val action: OfflineAction? = null,
    val error: String? = null,
    val canRemove: Boolean = false,
)

internal class RegionProgress(private val recognized: Boolean) {
    var revision = 0L
        private set
    var decision = OfflineDecision(OfflineOperationState.CHECKING)
        private set

    // A native observer may already have posted callbacks when its download is stopped.
    var observerGeneration = 0L
        private set

    fun acceptsObserver(generation: Long) = generation == observerGeneration && when (decision.state) {
        OfflineOperationState.CHECKING, OfflineOperationState.PREPARING,
        OfflineOperationState.RESUMING, OfflineOperationState.DOWNLOADING -> true
        else -> false
    }

    private var complete = false
    private var statusReadFailed = false

    private fun available(error: String? = null) = OfflineDecision(OfflineOperationState.COMPLETE,
        OfflineAction.MANAGE.takeIf { recognized }, error, canRemove = true)

    fun awaitingConfirmation(request: Long) = revision == request && when (decision.state) {
        OfflineOperationState.PREPARING, OfflineOperationState.PAUSING, OfflineOperationState.RESUMING -> true
        else -> false
    }

    fun beginRemoval(): Boolean {
        if (!decision.canRemove) return false
        revision++
        decision = OfflineDecision(OfflineOperationState.DELETING)
        return true
    }

    fun preparing() {
        revision++
        observerGeneration++
        decision = OfflineDecision(OfflineOperationState.PREPARING)
    }

    fun fail(error: String, readFailure: Boolean = false) {
        revision++
        statusReadFailed = readFailure
        decision = if (complete) available(error) else OfflineDecision(OfflineOperationState.FAILED,
            OfflineAction.RESUME.takeIf { recognized }, error, canRemove = true)
    }

    fun begin(action: OfflineAction): Boolean {
        if (action != decision.action) return false
        decision = when (action) {
            OfflineAction.PAUSE -> OfflineDecision(OfflineOperationState.PAUSING)
            OfflineAction.RESUME -> OfflineDecision(OfflineOperationState.RESUMING)
            else -> return false
        }
        if (action == OfflineAction.RESUME) observerGeneration++
        revision++
        return true
    }

    // Observer notifications have no request ID. Only a fresh explicit read can
    // contradict a settled state, and pending commands require matching evidence.
    fun report(active: Boolean, complete: Boolean = false, readRevision: Long? = null): Boolean {
        if (readRevision != null && readRevision != revision) return false
        if (decision.state == OfflineOperationState.DELETING) return false
        if (this.complete && readRevision == null) return false
        if (complete) {
            this.complete = true
            revision++
            if (decision.state != OfflineOperationState.COMPLETE) decision = available()
            return true
        }
        when (decision.state) {
            OfflineOperationState.PAUSING -> if (active) return false
            OfflineOperationState.FAILED -> {
                if (readRevision == null) return false
                if (!statusReadFailed && !active) {
                    // Refresh metrics without erasing the reason the download stopped.
                    revision++
                    return true
                }
            }
            OfflineOperationState.PREPARING, OfflineOperationState.RESUMING -> if (!active) return false
            OfflineOperationState.DOWNLOADING -> if (!active && readRevision == null) return false
            OfflineOperationState.PAUSED -> if (active && readRevision == null) return false
            else -> Unit
        }
        revision++
        this.complete = false
        decision = if (active) OfflineDecision(OfflineOperationState.DOWNLOADING, OfflineAction.PAUSE, canRemove = true)
            else OfflineDecision(OfflineOperationState.PAUSED, OfflineAction.RESUME.takeIf { recognized }, canRemove = true)
        return true
    }
}

internal class OfflineAttempts {
    private val creating = mutableSetOf<OfflineKey>()
    private val errors = mutableMapOf<OfflineKey, String>()

    fun begin(key: OfflineKey) {
        creating.add(key)
        errors.remove(key)
    }

    fun created(key: OfflineKey, region: RegionProgress) {
        creating.remove(key)
        region.preparing()
    }

    fun fail(key: OfflineKey, error: String) {
        creating.remove(key)
        errors[key] = error
    }

    fun decision(key: OfflineKey?, routeAvailable: Boolean, loaded: Boolean = true,
        loadError: String? = null, region: RegionProgress? = null): OfflineDecision {
        if (key in creating) return OfflineDecision(OfflineOperationState.PREPARING)
        if (loadError != null) {
            val known = region?.decision ?: return OfflineDecision(OfflineOperationState.UNAVAILABLE,
                OfflineAction.MANAGE, loadError)
            return known.copy(error = listOfNotNull(known.error, loadError).joinToString("\n"), canRemove = false)
        }
        if (!loaded) return OfflineDecision(OfflineOperationState.CHECKING)
        if (region != null) return region.decision
        val error = errors[key]
        return if (error != null) OfflineDecision(OfflineOperationState.FAILED,
            OfflineAction.RETRY.takeIf { routeAvailable }, error)
        else OfflineDecision(OfflineOperationState.NONE, OfflineAction.DOWNLOAD.takeIf { routeAvailable })
    }
}

internal fun isOrphanedOffline(recognized: Boolean, trailId: String?, trailIds: Set<String>) =
    !recognized || trailId !in trailIds

/** Missing native regions are removed from the in-memory list; their trails are untouched. */
internal fun staleRegionIds(knownIds: Set<Long>, nativeIds: Set<Long>) = knownIds - nativeIds
