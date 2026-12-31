package com.trailrelay.app.offline

import android.content.Context
import android.text.format.Formatter
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.trailrelay.app.R
import org.maplibre.android.offline.OfflineRegionStatus

enum class OfflineOperationState { NONE, UNAVAILABLE, CHECKING, PREPARING, PAUSING, RESUMING, DOWNLOADING, PAUSED, COMPLETE, FAILED, DELETING }

/** Only MapLibre's precise resource total is suitable for a percentage. */
fun preciseOfflinePercent(completed: Long, required: Long, precise: Boolean): Int? =
    if (precise && required > 0) ((completed.coerceIn(0, required) * 100) / required).toInt() else null

fun LinearProgressIndicator.showOfflineProgress(state: OfflineOperationState, status: OfflineRegionStatus?) {
    visibility = if (state == OfflineOperationState.PREPARING || state == OfflineOperationState.DOWNLOADING ||
        state == OfflineOperationState.PAUSING || state == OfflineOperationState.RESUMING ||
        state == OfflineOperationState.DELETING) android.view.View.VISIBLE else android.view.View.GONE
    if (visibility == android.view.View.GONE) return
    val percent = status?.let { preciseOfflinePercent(it.completedResourceCount, it.requiredResourceCount,
        it.isRequiredResourceCountPrecise) }
    isIndeterminate = percent == null || state != OfflineOperationState.DOWNLOADING
    if (!isIndeterminate) setProgressCompat(percent!!, true)
}

fun offlineProgressMetrics(context: Context, status: OfflineRegionStatus?): String = status?.let {
    buildString {
        append(context.getString(R.string.offline_tiles_downloaded, it.completedTileCount))
        if (it.completedResourceSize > 0) {
            append(" · ")
            append(context.getString(R.string.offline_bytes_downloaded,
                Formatter.formatFileSize(context, it.completedResourceSize)))
        }
        if (it.isRequiredResourceCountPrecise && it.requiredResourceCount > 0) {
            append("\n")
            append(context.getString(R.string.offline_resources_downloaded,
                it.completedResourceCount, it.requiredResourceCount))
        }
    }
}.orEmpty()

internal fun OfflineDecision.buttonLabel(): Int = when (action) {
    OfflineAction.DOWNLOAD -> R.string.download_offline_map
    OfflineAction.RETRY -> R.string.retry_offline
    OfflineAction.PAUSE -> R.string.pause_offline
    OfflineAction.RESUME -> R.string.resume_offline
    OfflineAction.MANAGE -> R.string.manage_offline
    null -> state.label()
}

fun OfflineOperationState.label(): Int = when (this) {
    OfflineOperationState.NONE -> R.string.offline_not_downloaded
    OfflineOperationState.CHECKING -> R.string.offline_checking
    OfflineOperationState.PREPARING -> R.string.offline_preparing
    OfflineOperationState.DOWNLOADING -> R.string.offline_downloading
    OfflineOperationState.PAUSING -> R.string.offline_pausing
    OfflineOperationState.RESUMING -> R.string.offline_resuming
    OfflineOperationState.PAUSED -> R.string.offline_paused
    OfflineOperationState.COMPLETE -> R.string.available_offline
    OfflineOperationState.UNAVAILABLE -> R.string.offline_failed
    OfflineOperationState.FAILED -> R.string.offline_download_failed
    OfflineOperationState.DELETING -> R.string.offline_removing
}
