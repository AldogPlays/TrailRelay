package com.trailrelay.app.trails

data class TrailDetailActions(
    val downloadTrail: Boolean,
    val openMap: Boolean,
)

fun trailDetailActions(local: Boolean, downloadingTrail: Boolean): TrailDetailActions =
    TrailDetailActions(
        downloadTrail = !local && !downloadingTrail,
        openMap = local,
    )
