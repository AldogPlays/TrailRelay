package com.trailrelay.app.trails

enum class RouteAction { OPEN_MAP, DOWNLOAD, REPAIR, REIMPORT }

data class TrailDetailActions(val primary: RouteAction?, val preview: Boolean)

fun trailDetailActions(source: TrailSource?, usable: Boolean, hasEntry: Boolean): TrailDetailActions = when {
    usable -> TrailDetailActions(RouteAction.OPEN_MAP, preview = false)
    source == TrailSource.IMPORTED -> TrailDetailActions(RouteAction.REIMPORT, preview = false)
    !hasEntry -> TrailDetailActions(null, preview = false)
    source == TrailSource.COMMUNITY -> TrailDetailActions(RouteAction.REPAIR, preview = true)
    else -> TrailDetailActions(RouteAction.DOWNLOAD, preview = true)
}
