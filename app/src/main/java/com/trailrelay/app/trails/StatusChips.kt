package com.trailrelay.app.trails

import android.content.res.ColorStateList
import androidx.appcompat.content.res.AppCompatResources
import com.google.android.material.chip.Chip
import com.google.android.material.color.MaterialColors
import com.trailrelay.app.R
import com.trailrelay.app.offline.OfflineOperationState
import com.trailrelay.app.map.MapMode

enum class RouteChipState { SAVED, NOT_SAVED, CHECKING, NEEDS_REPAIR, UNKNOWN, ERROR }

fun routeStatus(saved: Trail?, usable: Boolean): RouteChipState = when {
    saved == null -> RouteChipState.NOT_SAVED
    usable -> RouteChipState.SAVED
    else -> RouteChipState.NEEDS_REPAIR
}

enum class AerialChipState {
    OFFLINE, NOT_OFFLINE, CHECKING, PREPARING, PAUSING, RESUMING, DOWNLOADING, INCOMPLETE, ERROR, UNKNOWN, DELETING;
    companion object
}

fun AerialChipState.Companion.fromImagery(state: OfflineOperationState): AerialChipState = when (state) {
    OfflineOperationState.CHECKING -> AerialChipState.CHECKING
    OfflineOperationState.NONE -> AerialChipState.NOT_OFFLINE
    OfflineOperationState.PREPARING -> AerialChipState.PREPARING
    OfflineOperationState.PAUSING -> AerialChipState.PAUSING
    OfflineOperationState.RESUMING -> AerialChipState.RESUMING
    OfflineOperationState.DELETING -> AerialChipState.DELETING
    OfflineOperationState.DOWNLOADING -> AerialChipState.DOWNLOADING
    OfflineOperationState.PAUSED -> AerialChipState.INCOMPLETE
    OfflineOperationState.COMPLETE -> AerialChipState.OFFLINE
    OfflineOperationState.FAILED, OfflineOperationState.UNAVAILABLE -> AerialChipState.ERROR
}

private enum class Tone { COMPLETE, NEUTRAL, ACTIVE, RESUMABLE, ERROR }
private data class Pill(val label: Int, val icon: Int, val tone: Tone)

fun Chip.showRouteStatus(state: RouteChipState) {
    val pill = when (state) {
        RouteChipState.SAVED -> Pill(R.string.chip_route_saved, R.drawable.ic_status_check, Tone.COMPLETE)
        RouteChipState.NOT_SAVED -> Pill(R.string.chip_get_route, R.drawable.ic_status_download, Tone.NEUTRAL)
        RouteChipState.CHECKING -> Pill(R.string.chip_route_checking, R.drawable.ic_status_clock, Tone.ACTIVE)
        RouteChipState.NEEDS_REPAIR -> Pill(R.string.needs_repair, R.drawable.ic_status_warning, Tone.ERROR)
        RouteChipState.UNKNOWN -> Pill(R.string.chip_route_unknown, R.drawable.ic_status_warning, Tone.ERROR)
        RouteChipState.ERROR -> Pill(R.string.chip_route_error, R.drawable.ic_status_warning, Tone.ERROR)
    }
    show(pill)
}

fun Chip.showAerialStatus(state: AerialChipState, mode: MapMode = MapMode.AERIAL) {
    val pill = when (state) {
        AerialChipState.OFFLINE -> Pill(R.string.chip_aerial_offline, R.drawable.ic_status_check, Tone.COMPLETE)
        AerialChipState.NOT_OFFLINE -> Pill(R.string.chip_not_offline, R.drawable.ic_status_download, Tone.NEUTRAL)
        AerialChipState.CHECKING -> Pill(R.string.chip_aerial_checking, R.drawable.ic_status_clock, Tone.ACTIVE)
        AerialChipState.PREPARING -> Pill(R.string.chip_aerial_preparing, R.drawable.ic_status_clock, Tone.ACTIVE)
        AerialChipState.PAUSING -> Pill(R.string.offline_pausing, R.drawable.ic_status_clock, Tone.ACTIVE)
        AerialChipState.RESUMING -> Pill(R.string.offline_resuming, R.drawable.ic_status_clock, Tone.ACTIVE)
        AerialChipState.DOWNLOADING -> Pill(R.string.chip_downloading, R.drawable.ic_status_download, Tone.ACTIVE)
        AerialChipState.INCOMPLETE -> Pill(R.string.chip_resume_map, R.drawable.ic_status_play, Tone.RESUMABLE)
        AerialChipState.ERROR -> Pill(R.string.chip_aerial_error, R.drawable.ic_status_warning, Tone.ERROR)
        AerialChipState.UNKNOWN -> Pill(R.string.chip_unrecognized_map, R.drawable.ic_status_warning, Tone.ERROR)
        AerialChipState.DELETING -> Pill(R.string.chip_deleting_map, R.drawable.ic_status_clock, Tone.ACTIVE)
    }
    show(pill)
    if (state != AerialChipState.UNKNOWN) {
        val status = when (state) {
            AerialChipState.OFFLINE -> context.getString(R.string.map_status_offline)
            AerialChipState.ERROR -> context.getString(R.string.map_status_error)
            else -> context.getString(pill.label)
        }
        text = "${context.getString(mode.label)} · $status"
    }
}

private fun Chip.show(pill: Pill) {
    text = context.getString(pill.label)
    chipIcon = AppCompatResources.getDrawable(context, pill.icon)
    isChipIconVisible = true
    isCheckable = false
    isClickable = false
    isFocusable = false
    val (background, foreground) = when (pill.tone) {
        Tone.COMPLETE -> com.google.android.material.R.attr.colorPrimaryContainer to
            com.google.android.material.R.attr.colorOnPrimaryContainer
        Tone.NEUTRAL -> com.google.android.material.R.attr.colorSurfaceVariant to
            com.google.android.material.R.attr.colorOnSurfaceVariant
        Tone.ACTIVE -> com.google.android.material.R.attr.colorSecondary to
            com.google.android.material.R.attr.colorOnSecondary
        Tone.RESUMABLE -> com.google.android.material.R.attr.colorSurfaceVariant to
            com.google.android.material.R.attr.colorPrimary
        Tone.ERROR -> com.google.android.material.R.attr.colorSurfaceVariant to
            com.google.android.material.R.attr.colorError
    }
    chipBackgroundColor = ColorStateList.valueOf(MaterialColors.getColor(this, background))
    val ink = ColorStateList.valueOf(MaterialColors.getColor(this, foreground))
    chipIconTint = ink
    setTextColor(ink)
}
