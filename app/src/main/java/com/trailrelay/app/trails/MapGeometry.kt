package com.trailrelay.app.trails

import com.trailrelay.app.trails.community.CatalogEntry
import com.trailrelay.app.trails.community.toLocalTrail
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException

data class MapGeometry(
    val trail: Trail,
    val track: GpxTrack?,
    val routeStatus: RouteChipState,
    val preview: CatalogEntry? = null,
)

/** A broken Route File does not erase the Saved Trail or authorize a download. */
fun SavedGeometryCache.openSaved(trail: Trail): CompletableFuture<MapGeometry> =
    request(trail).handle { track, error ->
        val cause = if (error is CompletionException) error.cause else error
        if (cause != null && cause !is IOException && cause !is GpxException) throw cause
        MapGeometry(trail, track, routeStatus(trail, track != null))
    }

/** Only an explicit Community Preview can fall back to remote geometry. Run on a worker. */
fun resolveMapGeometry(saved: Trail?, cache: SavedGeometryCache,
                       catalog: () -> CatalogEntry?, fetchPreview: (CatalogEntry) -> GpxTrack): MapGeometry {
    val local = saved?.let { cache.openSaved(it).get() }
    if (local != null && (local.track != null || local.trail.source == TrailSource.IMPORTED)) return local

    val entry = catalog() ?: error("Open Community to refresh its catalog")
    val track = fetchPreview(entry)
    return MapGeometry(entry.toLocalTrail(track, "", 0L), track,
        local?.routeStatus ?: RouteChipState.NOT_SAVED, entry)
}
