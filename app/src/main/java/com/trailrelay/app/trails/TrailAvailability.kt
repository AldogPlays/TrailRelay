package com.trailrelay.app.trails

import com.trailrelay.app.map.MapMode
import com.trailrelay.app.offline.OfflineDownloads

fun imageryState(downloads: OfflineDownloads, trailId: String, mode: MapMode) =
    downloads.control(trailId, mode).decision.state
