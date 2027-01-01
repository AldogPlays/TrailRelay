package com.trailrelay.app.map

import com.trailrelay.app.R

internal enum class MapWarning(val message: Int) {
    STYLE(R.string.map_failed),
    STALLED(R.string.map_stalled),
    SOURCE(R.string.map_source_unavailable)
}

/** Only the active request may publish a style or change the map warning. */
internal class MapModeRequests(
    private val schedule: (Long, Runnable) -> Unit,
    private val onWarning: (MapWarning?) -> Unit,
) {
    private var current: Request? = null
    private var warning: MapWarning? = null
        set(value) {
            if (field == value) return
            field = value
            onWarning(value)
        }

    fun start(mode: MapMode): Request? {
        if (current?.mode == mode) return null
        return begin(mode)
    }

    fun retry(): Request? = if (warning != null) begin(checkNotNull(current).mode) else null

    private fun begin(mode: MapMode): Request {
        val request = Request(mode, current == null)
        current = request
        warning = null
        schedule(INITIAL_LOAD_MS) { request.checkInitialLoad() }
        return request
    }

    inner class Request(val mode: MapMode, val initial: Boolean) {
        private var loaded = false
        private var renderError = false
        private var deadlinePassed = false
        private val waitingFor = mode.rasterSourceIds.toMutableSet()
        private val unavailable = mutableSetOf<String>()
        private val failures = mutableMapOf<String, MutableSet<TileCoordinate>>()

        fun checkInitialLoad() {
            if (this !== current) return
            deadlinePassed = true
            if (warning == null) updateWarning()
        }

        private fun updateWarning() {
            warning = when {
                renderError -> MapWarning.STYLE
                unavailable.isNotEmpty() -> MapWarning.SOURCE
                deadlinePassed && waitingFor.isNotEmpty() -> MapWarning.STALLED
                else -> null
            }
        }

        private fun acceptsTiles(source: String) =
            this === current && loaded && source in mode.rasterSourceIds

        fun tileLoaded(source: String) {
            if (!acceptsTiles(source)) return
            failures.remove(source)
            unavailable.remove(source)
            waitingFor.remove(source)
            updateWarning()
        }

        fun tileFailed(source: String, tile: TileCoordinate) {
            if (!acceptsTiles(source) || source in unavailable) return
            // Require distinct misses close together. A cache or network hit resets this source.
            val misses = failures.getOrPut(source) { mutableSetOf() }
            if (!misses.add(tile)) return
            if (misses.size == SOURCE_FAILURE_THRESHOLD) {
                unavailable.add(source)
                updateWarning()
            } else {
                schedule(FAILURE_WINDOW_MS) { misses.remove(tile) }
            }
        }

        fun styleFailed() {
            if (this === current && !loaded) warning = MapWarning.STYLE
        }

        fun renderFailed() {
            if (this !== current) return
            renderError = true
            warning = MapWarning.STYLE
        }

        fun mapFinished() {
            if (this !== current || !loaded || !renderError) return
            renderError = false
            updateWarning()
        }

        fun styleLoaded(uri: String): Boolean {
            if (this !== current || uri != mode.styleUri || loaded) return false
            loaded = true
            updateWarning()
            return true
        }
    }

    private companion object {
        const val INITIAL_LOAD_MS = 30_000L
        const val FAILURE_WINDOW_MS = 30_000L
        const val SOURCE_FAILURE_THRESHOLD = 3
    }
}
