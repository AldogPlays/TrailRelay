package com.trailrelay.app.map

import com.trailrelay.app.trails.GpxTrack
import com.trailrelay.app.trails.MapGeometry
import com.trailrelay.app.trails.RouteChipState
import com.trailrelay.app.trails.Trail
import com.trailrelay.app.trails.community.CatalogEntry
import com.trailrelay.app.trails.community.communityTrailId
import com.trailrelay.app.trails.routeStatus

/** One route can be selected; a Community Preview is transient even when a Saved Trail needs repair. */
sealed interface MapSelection {
    data class Saved(val trailId: String) : MapSelection
    data class Preview(val catalogId: String) : MapSelection
}

enum class RouteOperation { NONE, OPENING, PREVIEW, DOWNLOAD }
enum class SelectionChange { NONE, RENDER, FIT, SHOW, CLEAR, OPEN_FAILED }

data class SaveOutcome(
    val change: SelectionChange,
    val confirmSave: Boolean,
    val refreshLibrary: Boolean = confirmSave,
)

/** Main-thread state. Request identity distinguishes repeated selections of the same trail. */
class MapSelectionState {
    class Request internal constructor(val fit: Boolean)

    class Save internal constructor(val request: Request, val entry: CatalogEntry, val repair: Boolean)

    private var previewRemoved = false
    private val pendingSaves = mutableSetOf<Save>()
    var current: Request? = null
        private set
    var selection: MapSelection? = null
        private set
    var trail: Trail? = null
        private set
    var track: GpxTrack? = null
        private set
    var entry: CatalogEntry? = null
        private set
    var status = RouteChipState.CHECKING
        private set
    var operation = RouteOperation.NONE
        private set
    var message: String? = null
        private set
    val busy get() = operation != RouteOperation.NONE
    val isBrowsing get() = selection == null

    fun select(next: MapSelection, fit: Boolean = true): Request {
        clear()
        selection = next
        operation = if (next is MapSelection.Saved) RouteOperation.OPENING else RouteOperation.PREVIEW
        return Request(fit).also { current = it }
    }

    fun clear() {
        current = null
        previewRemoved = false
        selection = null
        trail = null
        track = null
        entry = null
        status = RouteChipState.CHECKING
        message = null
        operation = RouteOperation.NONE
    }

    fun loaded(request: Request, geometry: MapGeometry): SelectionChange {
        if (current !== request || !busy) return SelectionChange.NONE
        return display(geometry, request.fit)
    }

    fun previewInfo(request: Request, saved: Trail?, catalogEntry: CatalogEntry?): SelectionChange {
        if (current !== request || operation != RouteOperation.PREVIEW) return SelectionChange.NONE
        trail = saved.takeUnless { previewRemoved }
        status = routeStatus(trail, false)
        entry = catalogEntry
        return SelectionChange.RENDER
    }

    fun libraryIds(snapshot: Request?, ids: Set<String>): SelectionChange {
        if (snapshot == null || current !== snapshot) return SelectionChange.NONE
        val focused = selection
        if (focused is MapSelection.Saved && focused.trailId !in ids) {
            clear()
            return SelectionChange.CLEAR
        }
        if (focused is MapSelection.Preview) previewRemoved = communityTrailId(focused.catalogId) !in ids
        if (focused is MapSelection.Preview && previewRemoved && status == RouteChipState.NEEDS_REPAIR) {
            status = RouteChipState.NOT_SAVED
            message = null
            if (track == null) trail = null
            return SelectionChange.RENDER
        }
        return SelectionChange.NONE
    }

    fun libraryGeometry(snapshot: Request?, geometry: MapGeometry): SelectionChange {
        if (snapshot == null || current !== snapshot) return SelectionChange.NONE
        when (val focused = selection) {
            is MapSelection.Preview -> {
                if (geometry.track == null || geometry.trail.id != communityTrailId(focused.catalogId))
                    return SelectionChange.NONE
            }
            is MapSelection.Saved -> {
                if (busy || focused.trailId != geometry.trail.id || track === geometry.track)
                    return SelectionChange.NONE
            }
            null -> return SelectionChange.NONE
        }
        return display(geometry, operation == RouteOperation.PREVIEW && snapshot.fit)
    }

    private fun display(geometry: MapGeometry, fit: Boolean): SelectionChange {
        if (geometry.preview == null) {
            if (selection is MapSelection.Preview) current = Request(false)
            selection = MapSelection.Saved(geometry.trail.id)
        }
        trail = geometry.trail
        track = geometry.track
        entry = geometry.preview
        status = if (geometry.preview != null && previewRemoved) RouteChipState.NOT_SAVED else geometry.routeStatus
        operation = RouteOperation.NONE
        message = null
        return if (fit && track != null) SelectionChange.FIT else SelectionChange.SHOW
    }

    fun startSave(): Save? {
        val preview = entry ?: return null
        if (selection !is MapSelection.Preview || busy || track == null) return null
        val request = Request(false)
        current = request
        operation = RouteOperation.DOWNLOAD
        message = null
        return Save(request, preview, status == RouteChipState.NEEDS_REPAIR).also { pendingSaves.add(it) }
    }

    /** A successful write belongs to the library even when the user has left the preview. */
    fun saveWritten(save: Save, geometry: MapGeometry): SaveOutcome {
        if (!pendingSaves.remove(save)) return SaveOutcome(SelectionChange.NONE, false)
        if (geometry.track == null) {
            // The index changed, but the new file could not be reopened. Keep the transient track.
            val focused = current === save.request
            if (focused) {
                status = RouteChipState.NEEDS_REPAIR
                operation = RouteOperation.NONE
            }
            return SaveOutcome(if (focused) SelectionChange.RENDER else SelectionChange.NONE,
                confirmSave = false, refreshLibrary = true)
        }
        return SaveOutcome(loaded(save.request, geometry), confirmSave = true)
    }

    fun saveFailed(save: Save, error: String): SaveOutcome {
        if (!pendingSaves.remove(save)) return SaveOutcome(SelectionChange.NONE, false)
        return SaveOutcome(failed(save.request, error), confirmSave = false)
    }

    fun failed(request: Request, error: String): SelectionChange {
        if (current !== request || !busy) return SelectionChange.NONE
        if (operation == RouteOperation.OPENING) {
            clear()
            return SelectionChange.OPEN_FAILED
        }
        operation = RouteOperation.NONE
        message = error
        return SelectionChange.RENDER
    }
}
