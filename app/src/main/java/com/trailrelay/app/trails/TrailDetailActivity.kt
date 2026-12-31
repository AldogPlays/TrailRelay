package com.trailrelay.app.trails

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.trailrelay.app.ui.ContentShell
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.ViewModelProvider
import com.trailrelay.app.R
import com.trailrelay.app.MainActivity
import com.trailrelay.app.map.MapMode
import com.trailrelay.app.offline.OfflineActivity
import com.trailrelay.app.offline.OfflineDownloads
import com.trailrelay.app.offline.OfflineOperationState
import com.trailrelay.app.offline.buttonLabel
import com.trailrelay.app.offline.offlineProgressMetrics
import com.trailrelay.app.offline.showOfflineProgress
import com.trailrelay.app.offline.label
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.chip.Chip
import com.trailrelay.app.trails.community.communityTrailId
import org.maplibre.android.MapLibre
import java.util.Locale

class TrailDetailActivity : AppCompatActivity() {
    private lateinit var model: TrailDetailModel
    private lateinit var downloads: OfflineDownloads
    private val reimport = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(model::reimport)
    }
    private var wasSavingRoute = false
    private var renderedFields: List<Pair<String, String>> = emptyList()
    private val offlineListener: () -> Unit = { render() }
    private val mapMode get() = MapMode.selected(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        ContentShell.install(this, R.string.trail_details, R.layout.activity_trail_detail, R.id.detail_root)
        downloads = OfflineDownloads.get(this)
        model = ViewModelProvider(this)[TrailDetailModel::class.java]
        model.initialize(intent.getStringExtra(EXTRA_LOCAL_ID), intent.getStringExtra(EXTRA_CATALOG_ID))
        findViewById<Button>(R.id.detail_primary).setOnClickListener {
            when (model.actions.primary) {
                RouteAction.OPEN_MAP -> model.trail?.let {
                    setResult(RESULT_OK, Intent().putExtra(MyTrailsActivity.EXTRA_TRAIL_ID, it.id))
                    finish()
                }
                RouteAction.REIMPORT -> reimport.launch(gpxDocumentTypes())
                RouteAction.REPAIR, RouteAction.DOWNLOAD -> model.download()
                null -> Unit
            }
        }
        findViewById<Button>(R.id.detail_preview).setOnClickListener {
            model.entry?.let { entry ->
                setResult(RESULT_OK, Intent().putExtra(MainActivity.EXTRA_PREVIEW_ID, entry.id))
                finish()
            }
        }
        findViewById<Button>(R.id.detail_source_action).setOnClickListener {
            model.entry?.sourceUrl?.let { url ->
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                catch (_: ActivityNotFoundException) {
                    findViewById<TextView>(R.id.detail_message).text = getString(R.string.no_browser)
                }
            }
        }
        model.onChange = ::render
        render()
    }

    private fun render() {
        val trail = model.trail
        val entry = model.entry
        val routeReady = trail != null && model.localUsable
        val actions = model.actions
        val reimporting = model.saving && actions.primary == RouteAction.REIMPORT
        if (wasSavingRoute && !model.saving && routeReady) {
            Snackbar.make(findViewById(R.id.detail_root), R.string.route_saved_snackbar, Snackbar.LENGTH_SHORT).show()
        }
        wasSavingRoute = model.saving
        val name = entry?.name ?: trail?.name
        findViewById<TextView>(R.id.detail_name).text = name ?: getString(R.string.trail_details)
        findViewById<TextView>(R.id.detail_source).text = when {
            trail?.source == TrailSource.IMPORTED -> getString(R.string.source_imported)
            entry != null || trail?.source == TrailSource.COMMUNITY -> getString(R.string.source_community)
            else -> ""
        }
        findViewById<TextView>(R.id.detail_status).text = when {
            reimporting -> getString(R.string.reimporting)
            model.saving -> getString(R.string.downloading_trail)
            model.loading -> getString(R.string.loading_trail)
            else -> ""
        }
        findViewById<TextView>(R.id.detail_status).visibility =
            if (model.saving || model.loading) View.VISIBLE else View.GONE
        findViewById<View>(R.id.detail_status_chips).visibility =
            if (trail != null || entry != null) View.VISIBLE else View.GONE
        findViewById<Chip>(R.id.detail_route_chip).showRouteStatus(when {
            model.saving || model.loading -> RouteChipState.CHECKING
            trail != null || entry != null -> routeStatus(trail, routeReady)
            else -> RouteChipState.ERROR
        })
        val statusTrailId = trail?.id ?: entry?.id?.let(::communityTrailId)
        val control = statusTrailId?.let { downloads.control(it, mapMode, routeReady) }
        val operation = control?.decision?.state ?: OfflineOperationState.CHECKING
        findViewById<Chip>(R.id.detail_aerial_chip).showAerialStatus(AerialChipState.fromImagery(operation), mapMode)
        findViewById<TextView>(R.id.detail_description).apply {
            text = entry?.description ?: trail?.description
            visibility = if (text.isNullOrBlank()) View.GONE else View.VISIBLE
        }
        val details = findViewById<LinearLayout>(R.id.detail_fields)
        findViewById<View>(R.id.detail_description_section).visibility =
            findViewById<TextView>(R.id.detail_description).visibility
        val distance = entry?.distanceMiles ?: trail?.distanceMeters?.div(1609.344)
        findViewById<TextView>(R.id.detail_summary).apply {
            text = listOfNotNull(distance?.let { String.format(Locale.getDefault(), "%.1f mi", it) },
                entry?.difficulty).joinToString(" · ")
            visibility = if (text.isBlank()) View.GONE else View.VISIBLE
        }
        findViewById<TextView>(R.id.detail_location).apply {
            text = listOfNotNull(entry?.region, entry?.state).joinToString(" · ")
            visibility = if (text.isBlank()) View.GONE else View.VISIBLE
        }
        val fields = listOfNotNull(entry?.vehicleTypes?.takeIf { it.isNotEmpty() }?.let {
            getString(R.string.vehicle_types_label) to it.joinToString(", ")
        })
        if (fields != renderedFields) {
            renderedFields = fields
            details.removeAllViews()
            fields.forEach { (label, value) -> field(details, label, value) }
        }
        findViewById<View>(R.id.detail_fields_card).visibility = if (trail == null && entry == null) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.detail_message).apply {
            text = model.message.orEmpty()
            visibility = if (text.isBlank()) View.GONE else View.VISIBLE
        }
        findViewById<LinearProgressIndicator>(R.id.detail_progress).visibility =
            if (model.loading || model.saving) View.VISIBLE else View.GONE
        val packageItem = control?.item
        findViewById<Button>(R.id.detail_primary).apply {
            text = getString(when {
                routeReady -> R.string.open_map
                reimporting -> R.string.reimporting
                model.saving -> R.string.downloading_route
                actions.primary == RouteAction.REIMPORT -> R.string.reimport
                actions.primary == RouteAction.REPAIR -> R.string.repair_route
                model.message?.startsWith("Download failed:") == true -> R.string.retry_download
                else -> R.string.download_trail
            })
            visibility = if (actions.primary != null || model.saving) View.VISIBLE else View.GONE
            isEnabled = !model.saving && !model.loading
        }
        findViewById<Button>(R.id.detail_preview).apply {
            visibility = if (actions.preview) View.VISIBLE else View.GONE
            isEnabled = !model.loading && !model.saving
        }
        findViewById<TextView>(R.id.detail_offline_state).apply {
            val error = control?.decision?.error
            text = if (control == null) "" else getString(mapMode.label) + " · " + getString(operation.label()) +
                (error?.let { "\n$it" } ?: "")
            visibility = if (text.isBlank()) View.GONE else View.VISIBLE
        }
        findViewById<LinearProgressIndicator>(R.id.detail_offline_progress)
            .showOfflineProgress(operation, packageItem?.status)
        findViewById<TextView>(R.id.detail_offline_metrics).apply {
            text = offlineProgressMetrics(this@TrailDetailActivity, packageItem?.status)
            visibility = if (text.isBlank() || operation == OfflineOperationState.NONE) View.GONE else View.VISIBLE
        }
        findViewById<View>(R.id.detail_offline_card).visibility =
            if (trail != null || packageItem != null) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.detail_offline_action).apply {
            visibility = if (control?.decision?.action != null || routeReady) View.VISIBLE else View.GONE
            isEnabled = control?.decision?.action != null
            setText(control?.decision?.buttonLabel() ?: R.string.offline_checking)
            setOnClickListener {
                if (control != null && control.key?.mode == mapMode && model.trail == trail) {
                    downloads.perform(control, trail.takeIf { model.localUsable }) {
                        startActivity(Intent(this@TrailDetailActivity, OfflineActivity::class.java)
                            .putExtra(MyTrailsActivity.EXTRA_TRAIL_ID, statusTrailId))
                    }
                }
            }
        }
        findViewById<Button>(R.id.detail_source_action).visibility =
            if (entry?.sourceUrl != null) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.detail_source_url).apply {
            text = entry?.sourceUrl.orEmpty()
            visibility = if (entry?.sourceUrl != null) View.VISIBLE else View.GONE
        }
    }

    private fun field(parent: LinearLayout, label: String, value: String) {
        val row = layoutInflater.inflate(R.layout.detail_metadata_row, parent, false)
        row.findViewById<TextView>(R.id.metadata_label).text = label
        row.findViewById<TextView>(R.id.metadata_value).text = value
        parent.addView(row)
    }

    override fun onStart() {
        super.onStart()
        downloads.listeners.add(offlineListener)
        downloads.refresh()
        model.refresh()
        render()
    }
    override fun onStop() {
        downloads.listeners.remove(offlineListener)
        super.onStop()
    }
    override fun onDestroy() {
        model.onChange = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_LOCAL_ID = "detailLocalId"
        const val EXTRA_CATALOG_ID = "detailCatalogId"
    }
}
