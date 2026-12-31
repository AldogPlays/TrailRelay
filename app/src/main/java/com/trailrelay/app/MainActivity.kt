package com.trailrelay.app

import android.location.Location
import com.trailrelay.app.trails.PreparedRoute
import com.trailrelay.app.trails.RoutePosition
import com.trailrelay.app.trails.TrailPositionQuality
import com.trailrelay.app.trails.TrackPoint
import android.Manifest
import android.content.Intent
import android.content.ActivityNotFoundException
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.trailrelay.app.ui.MapShell
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.radiobutton.MaterialRadioButton
import com.trailrelay.app.location.ForegroundLocation
import com.trailrelay.app.location.SpeedEstimator
import com.trailrelay.app.location.SpeedFix
import com.trailrelay.app.map.TrailMap
import com.trailrelay.app.map.MapOrientation
import com.trailrelay.app.map.MapMode
import com.trailrelay.app.map.MapSelection
import com.trailrelay.app.map.MapSelectionState
import com.trailrelay.app.map.MapTapDecision
import com.trailrelay.app.map.mapTapDecision
import com.trailrelay.app.offline.OfflineActivity
import com.trailrelay.app.offline.OfflineDownloads
import com.trailrelay.app.offline.OfflineOperationState
import com.trailrelay.app.offline.buttonLabel
import com.trailrelay.app.offline.offlineProgressMetrics
import com.trailrelay.app.offline.showOfflineProgress
import com.trailrelay.app.offline.label
import com.trailrelay.app.trails.AerialChipState
import com.trailrelay.app.trails.GpxParser
import com.trailrelay.app.trails.GpxTrack
import com.trailrelay.app.trails.MyTrailsActivity
import com.trailrelay.app.trails.RouteChipState
import com.trailrelay.app.trails.Trail
import com.trailrelay.app.trails.TrailDetailActivity
import com.trailrelay.app.trails.TrailSource
import com.trailrelay.app.trails.TrailStore
import com.trailrelay.app.trails.fromImagery
import com.trailrelay.app.trails.endpoints
import com.trailrelay.app.trails.gpxDocumentTypes
import com.trailrelay.app.trails.showAerialStatus
import com.trailrelay.app.trails.showRouteStatus
import com.trailrelay.app.trails.community.CatalogEntry
import com.trailrelay.app.trails.community.CommunityActivity
import com.trailrelay.app.trails.community.CommunityClient
import com.trailrelay.app.trails.community.communityTrailId
import com.trailrelay.app.trails.MapGeometry
import com.trailrelay.app.trails.openSaved
import com.trailrelay.app.trails.resolveMapGeometry
import com.trailrelay.app.trails.routeStatus
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.Executors
import org.maplibre.android.MapLibre
import org.maplibre.android.maps.MapView

class MainActivity : AppCompatActivity() {
    private enum class RouteOperation { NONE, OPENING, PREVIEW, DOWNLOAD }
    private lateinit var mapView: MapView
    private lateinit var trailMap: TrailMap
    private lateinit var location: ForegroundLocation
    private lateinit var status: TextView
    private lateinit var mapShell: MapShell
    private lateinit var offline: OfflineDownloads
    private val worker = Executors.newSingleThreadExecutor()
    private val browseWorker = Executors.newSingleThreadExecutor()
    private val contextWorker = Executors.newSingleThreadExecutor()
    private var contextBusy = false
    private var browseLoading = false
    private var browseAgain = false
    private lateinit var geometryCache: com.trailrelay.app.trails.SavedGeometryCache
    private var selectedEndpoints: com.trailrelay.app.trails.TrailEndpoints? = null
    private var lastLocationTiming = 0L
    private val selection = MapSelectionState()
    private var selectedTrail: Trail? = null
    private var selectedEntry: CatalogEntry? = null
    private var selectedTrack: GpxTrack? = null
    private var previewStatus = RouteChipState.CHECKING
    private var previewMessage: String? = null
    private var busy = false
    private var routeOperation = RouteOperation.NONE
    private var downloadFailed = false
    private var trailRequest = 0
    private var browseRequest = 0
    private var browseTracks: Map<String, GpxTrack> = emptyMap()
    private var browseInfo: Map<String, Trail> = emptyMap()
    private var catalogInfo: Map<String, CatalogEntry> = emptyMap()
    private lateinit var selectionBack: OnBackPressedCallback
    private var offlineRenderPending = false
    private val offlineRender = Runnable {
        offlineRenderPending = false
        if (!isDestroyed) renderCard()
    }
    private val offlineListener: () -> Unit = {
        if (::trailMap.isInitialized) trailMap.updateOfflineCoverage(offline.allPackages())
        if (selection.selection != null && !offlineRenderPending) {
            offlineRenderPending = true
            speedHandler.postDelayed(offlineRender, 250L)
        }
    }
    private var resumed = false
    private var locationStatus: Int? = null
    private var mapStatus: Int? = null
    private var permissionRequested = false
    private var orientation = MapOrientation.NORTH_UP
    private var mapMode = MapMode.AERIAL
    private var contextFix: Location? = null
    private var preparedTrack: GpxTrack? = null
    private var preparedRoute: PreparedRoute? = null
    private var projectedFix: Location? = null
    private var routePosition: RoutePosition? = null
    private val speedEstimator = SpeedEstimator()
    private val speedDiagnosticsEnabled by lazy {
        (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }
    private val speedHandler = Handler(Looper.getMainLooper())
    private val speedRefresh = object : Runnable {
        override fun run() {
            renderSpeed()
            if (resumed) speedHandler.postDelayed(this, 5_000L)
        }
    }

    private val destination = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            result.data?.getStringExtra(MyTrailsActivity.EXTRA_TRAIL_ID)?.let { selectLocal(it) }
                ?: result.data?.getStringExtra(EXTRA_PREVIEW_ID)?.let { selectPreview(it) }
        }
        refreshBrowse()
    }
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@registerForActivityResult
        worker.execute {
            val result = runCatching { TrailStore(applicationContext).use { it.import(uri) } }
            runOnUiThread {
                if (!isDestroyed) {
                    result.onSuccess {
                        Toast.makeText(this, getString(R.string.imported_trail, it.name), Toast.LENGTH_LONG).show()
                        refreshBrowse()
                    }.onFailure {
                        Toast.makeText(this, it.message ?: getString(R.string.import_failed), Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }
    private val permissionRequest = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (location.hasPermission()) refreshLocation() else {
            Log.w("TrailRelay", "Foreground location permission denied")
            locationStatus = R.string.permission_needed
            renderStatus()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Perf.configure(this)
        val activityStarted = Perf.start()
        geometryCache = com.trailrelay.app.trails.SavedGeometryCache(filesDir,
            com.trailrelay.app.trails.DerivedRouteCache(filesDir, report = Perf::routeCache)) { trail, file ->
            val started = Perf.start()
            val result = runCatching { file.inputStream().use(GpxParser::parse) }
            Perf.end("gpx_parse", started, "trail=${trail.id.hashCode()} success=${result.isSuccess}")
            result.getOrThrow()
        }
        enableEdgeToEdge()
        MapLibre.getInstance(this)
        offline = OfflineDownloads.get(this)
        setContentView(R.layout.activity_main)
        status = findViewById(R.id.status)
        mapShell = MapShell(this)
        findViewById<Button>(R.id.explore).setOnClickListener {
            if (supportFragmentManager.findFragmentByTag("explore") == null)
                ExploreSheet().show(supportFragmentManager, "explore")
        }
        mapView = findViewById(R.id.map_view)
        mapView.onCreate(savedInstanceState)
        orientation = MapOrientation.fromPreference(getSharedPreferences(SettingsActivity.PREFERENCES, MODE_PRIVATE)
            .getString(ORIENTATION_PREFERENCE, null))
        mapMode = MapMode.selected(this)
        trailMap = TrailMap(this, mapView, savedInstanceState, activityStarted, mapMode) {
            mapStatus = it
            renderStatus()
        }
        trailMap.setOrientation(orientation)
        trailMap.loadStyle(mapMode)
        renderOrientation()
        findViewById<ImageButton>(R.id.map_layers).setOnClickListener { showMapChooser() }
        renderModeControl()
        trailMap.onTrailTap = ::chooseMapHit
        trailMap.onPan = ::renderOrientation
        location = ForegroundLocation(this, { fix ->
            val measureLocation = SystemClock.elapsedRealtime() - lastLocationTiming >= 5_000L
            val locationStarted = if (measureLocation) Perf.start() else 0L
            if (measureLocation) lastLocationTiming = SystemClock.elapsedRealtime()
            contextFix = Location(fix)
            trailMap.showLocation(fix)
            val nowNanos = SystemClock.elapsedRealtimeNanos()
            val reading = speedEstimator.accept(SpeedFix(fix.latitude, fix.longitude,
                fix.accuracy, fix.elapsedRealtimeNanos, fix.speed.takeIf { fix.hasSpeed() }), nowNanos)
            if (speedDiagnosticsEnabled) {
                val ageMillis = (nowNanos - fix.elapsedRealtimeNanos) / 1_000_000L
                Log.d("TrailRelaySpeed", "provider=${fix.provider ?: "unknown"} " +
                    "hasSpeed=${fix.hasSpeed()} rawMps=${if (fix.hasSpeed()) fix.speed else "absent"} " +
                    "mph=${reading.mph ?: "unavailable"} ageMs=$ageMillis " +
                    "accuracyM=${if (fix.hasAccuracy()) fix.accuracy else "absent"} " +
                    "state=${reading.source.name.lowercase()}")
            }
            renderSpeed()
            Perf.end("location_ui", locationStarted)
        }) {
            locationStatus = it
            if (it == R.string.location_disabled || it == R.string.permission_needed ||
                it == R.string.location_failed) clearSpeed()
            renderStatus()
        }
        findViewById<ImageButton>(R.id.zoom_in).setOnClickListener { trailMap.zoomBy(1.0) }
        findViewById<ImageButton>(R.id.zoom_out).setOnClickListener { trailMap.zoomBy(-1.0) }
        findViewById<ImageButton>(R.id.orientation).setOnClickListener {
            orientation = trailMap.nextOrientationPress()
            getSharedPreferences(SettingsActivity.PREFERENCES, MODE_PRIVATE).edit {
                putString(ORIENTATION_PREFERENCE, orientation.name)
            }
            val resumedFollow = trailMap.setOrientation(orientation, userInitiated = true)
            if (resumedFollow) {
                if (!location.hasPermission()) requestLocation() else {
                    location.stop()
                    refreshLocation()
                }
            }
            renderOrientation()
        }
        findViewById<View>(R.id.network_status).setOnClickListener {
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.map_source_status).setMessage(R.string.map_source_unavailable)
                .setPositiveButton(R.string.retry_map) { _, _ -> trailMap.retryStyle() }
                .setNegativeButton(android.R.string.ok, null).show()
        }
        findViewById<ImageButton>(R.id.recenter).setOnClickListener {
            if (!location.hasPermission()) requestLocation() else {
                val hasFix = trailMap.recenter()
                renderOrientation()
                location.stop()
                refreshLocation()
                if (!hasFix) Log.i("TrailRelay", "Recenter waiting for a fresh location")
            }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() { clearSelection() }
        }.also { selectionBack = it })
        findViewById<Button>(R.id.selection_clear).setOnClickListener { clearSelection() }
        findViewById<Button>(R.id.selection_open_maps).setOnClickListener { openSelectedTrailInMaps() }
        findViewById<View>(R.id.selection_summary_content).setOnClickListener { mapShell.toggleExpanded() }
        findViewById<ImageButton>(R.id.selection_expand).setOnClickListener { mapShell.toggleExpanded() }
        findViewById<Button>(R.id.selection_details).setOnClickListener {
            val intent = Intent(this, TrailDetailActivity::class.java)
            when (val current = selection.selection) {
                is MapSelection.Saved -> intent.putExtra(TrailDetailActivity.EXTRA_LOCAL_ID, current.trailId)
                is MapSelection.Preview -> intent.putExtra(TrailDetailActivity.EXTRA_CATALOG_ID, current.catalogId)
                null -> return@setOnClickListener
            }
            destination.launch(intent)
        }
        savedInstanceState?.getString("selectedTrailId")?.let { selectLocal(it, false) }
        savedInstanceState?.getString("previewCatalogId")?.let { selectPreview(it, false) }
        permissionRequested = savedInstanceState?.getBoolean("permissionRequested") ?: false
        if (!location.hasPermission() && !permissionRequested) requestLocation()
    }

    fun openTopDestination(target: TopDestination?) {
        when (target) {
            TopDestination.MY_TRAILS -> destination.launch(Intent(this, MyTrailsActivity::class.java))
            TopDestination.COMMUNITY -> destination.launch(Intent(this, CommunityActivity::class.java))
            TopDestination.OFFLINE -> destination.launch(Intent(this, OfflineActivity::class.java))
            TopDestination.SETTINGS -> destination.launch(Intent(this, SettingsActivity::class.java))
            null -> picker.launch(gpxDocumentTypes())
        }
    }

    private fun showMapChooser() {
        val padding = resources.getDimensionPixelSize(R.dimen.space_content)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, 0, padding, padding)
        }
        val choices = RadioGroup(this)
        content.addView(choices)
        val credit = TextView(this).apply {
            setText(R.string.map_credit_line)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
            minHeight = resources.getDimensionPixelSize(R.dimen.touch_target)
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(resources.getDimensionPixelSize(R.dimen.space_related), 0, 0, 0)
            contentDescription = getString(R.string.map_attribution_description)
            setOnClickListener {
                MaterialAlertDialogBuilder(this@MainActivity).setTitle(R.string.map_attribution_short)
                    .setMessage(getString(R.string.map_attribution_details, getString(mapMode.credit)))
                    .setPositiveButton(android.R.string.ok, null).show()
            }
        }
        content.addView(credit)
        val dialog = MaterialAlertDialogBuilder(this).setTitle(R.string.map_title).setView(content)
            .setNegativeButton(android.R.string.cancel, null).create()
        MapMode.entries.forEach { mode ->
            choices.addView(MaterialRadioButton(this).apply {
                setText(mode.label)
                isChecked = mode == mapMode
                minHeight = resources.getDimensionPixelSize(R.dimen.touch_target)
                setOnClickListener {
                    dialog.dismiss()
                    if (mode != mapMode) {
                        mapMode = mode
                        getSharedPreferences(SettingsActivity.PREFERENCES, MODE_PRIVATE).edit {
                            putString(MapMode.PREFERENCE, mode.id)
                        }
                        trailMap.loadStyle(mode)
                        trailMap.updateOfflineCoverage(offline.allPackages())
                        renderModeControl()
                        renderCard()
                        renderStatus()
                    }
                }
            })
        }
        dialog.show()
    }

    private fun renderModeControl() {
        findViewById<ImageButton>(R.id.map_layers).apply {
            contentDescription = getString(R.string.map_selector_current, getString(mapMode.label))
            tooltipText = contentDescription
        }
    }

    private fun refreshBrowse() {
        if (browseLoading) { browseAgain = true; return }
        browseLoading = true
        val request = ++browseRequest
        val selectionAtStart = trailRequest
        val started = Perf.start()
        browseWorker.execute {
            val result = runCatching {
                val dbStarted = Perf.start()
                val trails = TrailStore(applicationContext).use { it.list() }
                Perf.end("browse_db", dbStarted, "routes=${trails.size}")
                geometryCache.retain(trails.map { it.id }.toSet())
                runOnUiThread {
                    if (!isDestroyed && request == browseRequest) {
                        val ids = trails.map { it.id }.toSet()
                        browseInfo = trails.associateBy(Trail::id)
                        browseTracks = browseTracks.filterKeys { it in ids }
                        if (selectionAtStart == trailRequest && !busy) {
                            val current = selection.selection
                            if (current is MapSelection.Saved && current.trailId !in ids) clearSelection()
                            if (current is MapSelection.Preview && previewStatus == RouteChipState.NEEDS_REPAIR &&
                                communityTrailId(current.catalogId) !in ids) {
                                previewStatus = RouteChipState.NOT_SAVED
                                previewMessage = null
                                renderCard()
                            }
                        }
                        trailMap.showBrowseTrails(browseTracks)
                    }
                }
                // Each completion is published independently; a slow/broken GPX cannot gate the library.
                var remaining = trails.size // Read/written only by the main-thread completion callbacks.
                var published = false
                if (trails.isEmpty()) runOnUiThread { finishBrowse(request, started) }
                trails.forEach { trail ->
                    geometryCache.request(trail).whenComplete { track, error ->
                        runOnUiThread {
                            if (!isDestroyed && request == browseRequest) {
                                if (error == null) {
                                    if (!published) {
                                        published = true
                                        Perf.end("browse_first_available", started)
                                    }
                                    if (browseTracks[trail.id] !== track) {
                                        browseTracks = browseTracks + (trail.id to track)
                                        trailMap.showBrowseTrails(browseTracks)
                                    }
                                } else {
                                    browseTracks = browseTracks - trail.id
                                    trailMap.showBrowseTrails(browseTracks)
                                }
                                if (selectionAtStart == trailRequest) refreshSelectedRoute(trail, track)
                                remaining--
                                if (remaining == 0) finishBrowse(request, started)
                            }
                        }
                    }
                }
                val entries = CommunityClient(applicationContext).cached().orEmpty()
                runOnUiThread {
                    if (!isDestroyed && request == browseRequest) {
                        catalogInfo = entries.associateBy(CatalogEntry::id)
                        if (selection.selection is MapSelection.Saved) {
                            selectedEntry = selectedTrail?.remoteId?.let(catalogInfo::get)
                            renderCard()
                        }
                    }
                }
            }
            result.onFailure {
                runOnUiThread {
                    if (!isDestroyed && request == browseRequest) {
                        Toast.makeText(this, R.string.library_load_failed, Toast.LENGTH_LONG).show()
                        finishBrowse(request, started)
                    }
                }
            }
        }
    }

    /** Reconcile a Route File repaired or damaged while Trail Details was open. */
    private fun refreshSelectedRoute(trail: Trail, track: GpxTrack?) {
        when (val current = selection.selection) {
            is MapSelection.Saved -> {
                if (busy || current.trailId != trail.id || selectedTrack === track) return
            }
            is MapSelection.Preview -> {
                if (track == null || trail.id != communityTrailId(current.catalogId)) return
                if (routeOperation == RouteOperation.DOWNLOAD || previewStatus == RouteChipState.CHECKING) return
                ++trailRequest
                busy = false
                routeOperation = RouteOperation.NONE
                selection.saved(trail.id)
            }
            null -> return
        }
        selectedTrail = trail
        selectedTrack = track
        previewMessage = null
        if (track == null) trailMap.beginSelection() else trailMap.showTrail(trail, track, false)
        renderCard()
    }

    private fun finishBrowse(request: Int, started: Long) {
        if (isDestroyed || request != browseRequest || !browseLoading) return
        Perf.end("browse_available", started, "routes=${browseTracks.size}")
        Perf.end("route_cache", started, geometryCache.diskSummary())
        browseLoading = false
        if (browseAgain) { browseAgain = false; refreshBrowse() }
    }

    private fun chooseMapHit(ids: List<String>) {
        val candidates = ids.mapNotNull(browseInfo::get)
        when (val decision = mapTapDecision(candidates.map(Trail::id))) {
            MapTapDecision.None -> return
            is MapTapDecision.Select -> { selectLocal(decision.trailId); return }
            is MapTapDecision.Choose -> Unit
        }
        val dialog = BottomSheetDialog(this, R.style.ThemeOverlay_TrailRelay_BottomSheet)
        val padding = resources.getDimensionPixelSize(R.dimen.space_content)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        content.addView(TextView(this).apply {
            text = getString(R.string.choose_trail)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleLarge)
        })
        candidates.forEach { trail ->
            val detail = listOfNotNull(String.format(Locale.getDefault(), "%.1f mi", trail.distanceMeters / 1609.344),
                trail.remoteId?.let(catalogInfo::get)?.difficulty,
                getString(if (trail.source == TrailSource.IMPORTED) R.string.source_imported else R.string.source_community))
                .joinToString(" · ")
            content.addView(layoutInflater.inflate(R.layout.chooser_action, content, false).apply {
                this as MaterialButton
                text = "${trail.name}\n$detail"
                isAllCaps = false
                setOnClickListener { dialog.dismiss(); selectLocal(trail.id) }
            }, LinearLayout.LayoutParams(-1, -2))
        }
        dialog.setContentView(androidx.core.widget.NestedScrollView(this).apply { addView(content) })
        dialog.show()
    }

    private fun selectLocal(id: String, fit: Boolean = true) {
        selection.select(MapSelection.Saved(id))
        mapShell.setSelectionVisible(true, resetCollapsed = true)
        selectedTrail = null
        selectedEntry = null
        selectedTrack = null
        previewMessage = null
        busy = true
        routeOperation = RouteOperation.OPENING
        trailMap.beginSelection()
        renderCard()
        val request = ++trailRequest
        fun publish(geometry: MapGeometry?) {
            runOnUiThread {
                if (!isDestroyed && request == trailRequest) {
                    busy = false
                    routeOperation = RouteOperation.NONE
                    if (geometry == null) {
                        clearSelection()
                        Toast.makeText(this, R.string.trail_open_failed, Toast.LENGTH_LONG).show()
                    } else {
                        selectedTrail = geometry.trail
                        selectedEntry = geometry.trail.remoteId?.let(catalogInfo::get)
                        selectedTrack = geometry.track
                        geometry.track?.let { trailMap.showTrail(geometry.trail, it, fit) }
                        renderCard()
                    }
                }
            }
        }
        // Metadata reads are independent of Community networking. Keep this lane free during parsing.
        browseWorker.execute {
            runCatching {
                val trail = TrailStore(applicationContext).use { it.get(id) }
                if (trail == null) publish(null)
                else geometryCache.openSaved(trail).whenComplete { geometry, _ -> publish(geometry) }
            }.onFailure { publish(null) }
        }
    }

    private fun selectPreview(id: String, fit: Boolean = true) {
        selection.select(MapSelection.Preview(id))
        mapShell.setSelectionVisible(true, resetCollapsed = true)
        selectedTrail = null
        selectedTrack = null
        selectedEntry = null
        previewMessage = null
        downloadFailed = false
        trailMap.beginSelection()
        loadPreview(fit)
    }

    private fun loadPreview(fit: Boolean = true) {
        val current = selection.selection as? MapSelection.Preview ?: return
        val request = ++trailRequest
        busy = true
        previewStatus = RouteChipState.CHECKING
        routeOperation = RouteOperation.PREVIEW
        previewMessage = null
        renderCard()
        worker.execute {
            val result = runCatching {
                val saved = TrailStore(applicationContext).use { it.get(communityTrailId(current.catalogId)) }
                resolveMapGeometry(saved, geometryCache, {
                    runOnUiThread {
                        if (!isDestroyed && request == trailRequest) {
                            previewStatus = routeStatus(saved, false)
                            selectedTrail = saved
                        }
                    }
                    CommunityClient(applicationContext).cached()?.firstOrNull { it.id == current.catalogId }
                }) { entry ->
                    runOnUiThread {
                        if (!isDestroyed && request == trailRequest) { selectedEntry = entry; renderCard() }
                    }
                    val bytes = ByteArrayOutputStream().also { CommunityClient.download(entry.gpxUrl, it) }
                    bytes.toByteArray().inputStream().use(GpxParser::parse)
                }
            }
            runOnUiThread {
                if (!isDestroyed && request == trailRequest) {
                    busy = false
                    routeOperation = RouteOperation.NONE
                    result.onSuccess { (trail, track, status, preview) ->
                        previewStatus = status
                        selectedEntry = preview ?: trail.remoteId?.let(catalogInfo::get)
                        selectedTrail = trail
                        selectedTrack = track
                        if (preview == null) selection.saved(trail.id)
                        if (track != null) trailMap.showTrail(trail, track, fit)
                        renderCard()
                    }.onFailure {
                        previewMessage = getString(R.string.preview_failed, it.message ?: getString(R.string.check_connection))
                        renderCard()
                    }
                }
            }
        }
    }

    private fun downloadPreview() {
        val entry = selectedEntry ?: return
        selectedTrack ?: return
        val repair = previewStatus == RouteChipState.NEEDS_REPAIR
        val request = ++trailRequest
        busy = true
        routeOperation = RouteOperation.DOWNLOAD
        downloadFailed = false
        previewMessage = null
        renderCard()
        worker.execute {
            val result = runCatching { TrailStore(applicationContext).use { store ->
                store.downloadIfMissing(entry, repair).let { it to geometryCache.request(it).get() }
            } }
            runOnUiThread {
                if (!isDestroyed && request == trailRequest) {
                    busy = false
                    routeOperation = RouteOperation.NONE
                    result.onSuccess { (trail, savedTrack) ->
                        selection.saved(trail.id)
                        selectedTrail = trail
                        selectedTrack = savedTrack
                        trailMap.showTrail(trail, savedTrack, false)
                        refreshBrowse()
                        renderCard()
                        Snackbar.make(findViewById(R.id.main), R.string.route_saved_snackbar,
                            Snackbar.LENGTH_SHORT).show()
                    }.onFailure {
                        downloadFailed = true
                        previewMessage = getString(R.string.download_failed, it.message ?: getString(R.string.check_connection))
                        renderCard()
                    }
                }
            }
        }
    }

    private fun clearSelection() {
        ++trailRequest
        selection.clear()
        selectedTrail = null
        selectedTrack = null
        selectedEntry = null
        previewMessage = null
        busy = false
        routeOperation = RouteOperation.NONE
        downloadFailed = false
        trailMap.clearTrail()
        trailMap.showBrowseTrails(browseTracks)
        renderCard()
    }

    private fun renderCard() {
        renderTrailPosition()
        renderOrientation()
        val current = selection.selection
        selectionBack.isEnabled = current != null
        mapShell.setSelectionVisible(current != null)
        if (current == null) return
        val preview = current is MapSelection.Preview
        val trail = selectedTrail
        val routeState = when {
            busy -> RouteChipState.CHECKING
            preview -> previewStatus
            else -> routeStatus(trail, selectedTrack != null)
        }
        val needsRepair = routeState == RouteChipState.NEEDS_REPAIR
        val entry = selectedEntry
        val trailId = if (current is MapSelection.Preview) communityTrailId(current.catalogId) else trail?.id
        val control = trailId?.let { offline.control(it, mapMode, !preview && selectedTrack != null) }
        val offlineState = control?.decision?.state ?: OfflineOperationState.CHECKING
        val offlineItem = control?.item
        trailMap.setOfflineTrail(trailId?.takeIf { offlineState == OfflineOperationState.COMPLETE })
        findViewById<TextView>(R.id.selection_name).text = entry?.name ?: trail?.name
            ?: getString(if (preview) R.string.community_preview else R.string.loading_trail)
        val distance = (entry?.distanceMiles ?: trail?.distanceMeters?.div(1609.344))?.let {
                String.format(Locale.getDefault(), "%.1f mi", it)
            }
        findViewById<TextView>(R.id.selection_summary_meta).text = listOfNotNull(distance, entry?.difficulty)
            .joinToString(" · ")
        findViewById<TextView>(R.id.selection_summary_status).apply {
            text = when {
                needsRepair -> getString(R.string.needs_repair)
                routeOperation == RouteOperation.PREVIEW -> getString(R.string.loading_preview)
                routeOperation == RouteOperation.DOWNLOAD -> getString(R.string.downloading_route)
                preview -> getString(R.string.preview_not_saved_short)
                trail != null -> getString(R.string.route_saved_summary)
                routeOperation == RouteOperation.OPENING -> getString(R.string.loading_trail)
                else -> ""
            }
            visibility = if (text.isBlank()) View.GONE else View.VISIBLE
        }
        findViewById<TextView>(R.id.selection_meta).apply {
            text = listOfNotNull(entry?.region, entry?.state).joinToString(" · ")
            visibility = if (text.isBlank()) View.GONE else View.VISIBLE
        }
        findViewById<TextView>(R.id.selection_vehicles).text = entry?.vehicleTypes?.joinToString(", ")
        findViewById<View>(R.id.selection_vehicles_row).visibility =
            if (entry?.vehicleTypes.isNullOrEmpty()) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.selection_source).text = getString(when {
            trail?.source == TrailSource.IMPORTED -> R.string.source_imported
            entry != null || trail?.source == TrailSource.COMMUNITY -> R.string.source_community
            else -> R.string.community_preview
        })
        findViewById<TextView>(R.id.selection_description).apply {
            text = entry?.description ?: trail?.description
            visibility = if (text.isNullOrBlank()) View.GONE else View.VISIBLE
        }
        findViewById<View>(R.id.selection_description_section).visibility =
            findViewById<TextView>(R.id.selection_description).visibility
        findViewById<Chip>(R.id.selection_route_chip).showRouteStatus(routeState)
        findViewById<Chip>(R.id.selection_aerial_chip).showAerialStatus(
            AerialChipState.fromImagery(offlineState), mapMode)
        findViewById<TextView>(R.id.selection_message).apply {
            text = when (routeOperation) {
                RouteOperation.OPENING -> getString(R.string.loading_trail)
                RouteOperation.PREVIEW -> getString(R.string.loading_preview)
                RouteOperation.DOWNLOAD -> getString(R.string.downloading_trail)
                RouteOperation.NONE -> previewMessage ?: when {
                    needsRepair && preview -> getString(R.string.preview_needs_repair)
                    needsRepair -> getString(R.string.repair_in_details)
                    preview -> getString(R.string.preview_not_saved)
                    else -> ""
                }
            }
            visibility = if (text.isBlank()) View.GONE else View.VISIBLE
        }
        findViewById<LinearProgressIndicator>(R.id.selection_progress).apply {
            if (busy) {
                isIndeterminate = true
                visibility = View.VISIBLE
            } else showOfflineProgress(offlineState, offlineItem?.status)
        }
        findViewById<TextView>(R.id.selection_offline_state).apply {
            val metrics = if (offlineState == OfflineOperationState.DOWNLOADING ||
                offlineState == OfflineOperationState.PAUSED) offlineProgressMetrics(this@MainActivity,
                offlineItem?.status) else ""
            val error = control?.decision?.error
            text = if (control == null || preview && offlineItem == null) "" else
                getString(mapMode.label) + " · " + getString(offlineState.label()) +
                    metrics.takeIf(String::isNotBlank)?.let { "\n$it" }.orEmpty() +
                    error?.let { "\n$it" }.orEmpty()
            visibility = if (text.isBlank()) View.GONE else View.VISIBLE
        }
        findViewById<Button>(R.id.selection_details).isEnabled = trail != null || entry != null
        findViewById<Button>(R.id.selection_open_maps).visibility =
            if (selectedEndpoints != null) View.VISIBLE else View.GONE
        val primary = findViewById<Button>(R.id.selection_action)
        val retainedMap = findViewById<Button>(R.id.selection_retained_map)
        retainedMap.visibility = if (preview && offlineItem != null) View.VISIBLE else View.GONE
        primary.visibility = if (preview || trail != null && (!needsRepair || offlineItem != null))
            View.VISIBLE else View.GONE
        if (preview) {
            primary.setText(when {
                routeOperation == RouteOperation.DOWNLOAD -> R.string.downloading_route
                selectedTrack == null -> R.string.retry_preview
                needsRepair -> R.string.repair_route
                downloadFailed -> R.string.retry_download
                else -> R.string.download_trail
            })
            primary.isEnabled = !busy
            primary.setOnClickListener {
                if (current == selection.selection && !busy) {
                    if (selectedTrack == null) loadPreview() else downloadPreview()
                }
            }
        }
        val mapAction = if (preview) retainedMap else primary
        mapAction.setText(control?.decision?.buttonLabel() ?: R.string.offline_checking)
        mapAction.isEnabled = control?.decision?.action != null && (preview || !busy)
        mapAction.setOnClickListener {
            if (current != selection.selection || control == null || control.key?.mode != mapMode) return@setOnClickListener
            offline.perform(control, trail?.takeIf { !preview && selectedTrack != null }) {
                destination.launch(Intent(this, OfflineActivity::class.java)
                    .putExtra(MyTrailsActivity.EXTRA_TRAIL_ID, trailId))
            }
            renderCard()
        }
        mapShell.refreshContentHeight()
        renderStatus()
    }

    private fun requestLocation() {
        permissionRequested = true
        permissionRequest.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    private fun refreshLocation() {
        val allowed = location.hasPermission()
        trailMap.setLocationAllowed(allowed)
        if (!allowed) {
            location.stop()
            clearSpeed()
            locationStatus = R.string.permission_needed
            renderStatus()
        } else if (resumed) location.start()
    }

    private fun renderStatus() {
        val network = getSystemService(ConnectivityManager::class.java)
        val hasInternet = network.getNetworkCapabilities(network.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val coverageWarning = selectedTrail?.takeIf { !hasInternet &&
            offline.loaded && offline.loadError == null && offline.packageFor(it.id, mapMode)?.complete != true }
            ?.let { getString(R.string.map_coverage_unavailable, getString(mapMode.label)) }
        status.text = listOfNotNull(locationStatus).map(::getString).joinToString("\n")
        status.visibility = if (status.text.isBlank()) View.GONE else View.VISIBLE
        findViewById<View>(R.id.network_status).visibility = if (mapStatus != null || coverageWarning != null)
            View.VISIBLE else View.GONE
    }

    private fun renderOrientation() {
        findViewById<ImageButton>(R.id.orientation).apply {
            setImageResource(if (trailMap.northResetPending || orientation == MapOrientation.NORTH_UP) R.drawable.ic_north_up
                else R.drawable.ic_heading_up)
            contentDescription = getString(if (trailMap.northResetPending) R.string.orientation_reset_north
                else if (orientation == MapOrientation.NORTH_UP)
                R.string.orientation_north_up else R.string.orientation_heading_up)
            tooltipText = contentDescription
            isActivated = orientation == MapOrientation.HEADING_UP && !trailMap.northResetPending
        }
    }

    private fun clearSpeed() {
        contextFix = null
        speedEstimator.reset()
        renderSpeed()
    }

    private fun renderSpeed() {
        renderTrailPosition()
        val mph = speedEstimator.reading(SystemClock.elapsedRealtimeNanos()).mph
        findViewById<TextView>(R.id.speed_hud).text = if (mph == null)
            getString(R.string.speed_unavailable) else getString(R.string.speed_mph, mph)
    }

    private fun renderTrailPosition() {
        val view = findViewById<View>(R.id.trail_position)
        if (preparedTrack !== selectedTrack) {
            preparedTrack = selectedTrack
            preparedRoute = null
            selectedEndpoints = null
            projectedFix = null
            routePosition = null
        }
        val fix = contextFix
        val quality = TrailPositionQuality
        val age = fix?.let { (SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) / 1_000_000L }
        val usable = fix != null && age != null && quality.usable(age, fix.accuracy)
        val track = selectedTrack
        if (!contextBusy && track != null && (preparedRoute == null || usable && projectedFix !== fix)) {
            contextBusy = true
            val retained = preparedRoute
            val inputFix = fix.takeIf { usable }
            contextWorker.execute {
                val prepareStarted = Perf.start()
                val route = retained ?: PreparedRoute(track)
                val endpoints = if (retained == null) track.endpoints() else null
                if (retained == null) Perf.end("context_prepare", prepareStarted)
                val projectionStarted = Perf.start()
                val position = inputFix?.let { route.nearest(TrackPoint(it.latitude, it.longitude)) }
                if (inputFix != null) Perf.end("context_project", projectionStarted)
                runOnUiThread {
                    if (!isDestroyed) {
                        contextBusy = false
                        if (selectedTrack === track) {
                            preparedRoute = route
                            if (retained == null) selectedEndpoints = endpoints
                            projectedFix = inputFix
                            routePosition = position
                        }
                        if (selectedTrack === track && retained == null) renderCard() else renderTrailPosition()
                    }
                }
            }
        }
        // Keep the last still-fresh result visible while the newest fix is being projected.
        // Its own timestamp and accuracy control display; never relabel old analysis as a new fix.
        val positionFix = projectedFix
        val position = routePosition.takeIf { usable && positionFix != null && quality.usable(
            (SystemClock.elapsedRealtimeNanos() - positionFix.elapsedRealtimeNanos) / 1_000_000L,
            positionFix.accuracy) }
        var changed = false
        fun show(target: View, visible: Boolean) {
            val visibility = if (visible) View.VISIBLE else View.GONE
            if (target.visibility != visibility) { target.visibility = visibility; changed = true }
        }
        fun metric(id: Int, text: String, description: String) {
            findViewById<TextView>(id).apply {
                if (this.text.toString() != text) { this.text = text; changed = true }
                contentDescription = description
            }
        }
        show(view, preparedRoute?.isValid == true)
        show(findViewById(R.id.position_unavailable), position == null)
        show(findViewById(R.id.position_metrics), position != null)
        val loop = selectedEndpoints?.end == null && selectedEndpoints != null
        show(findViewById(R.id.position_loop), loop && position != null)
        show(findViewById(R.id.position_a_group), !loop)
        show(findViewById(R.id.position_b_group), !loop)
        if (position != null) {
            val accuracy = positionFix!!.accuracy
            fun distance(meters: Double): String = when {
                meters / 0.3048 < quality.roundingFeet(accuracy) ->
                    getString(R.string.trail_position_distance_within, quality.roundingFeet(accuracy))
                meters < 160.9344 ->
                    getString(R.string.trail_position_distance_feet, quality.roundedFeet(meters, accuracy))
                else -> getString(R.string.trail_position_distance_miles, meters / 1609.344)
            }
            for ((id, label, meters) in listOf(Triple(R.id.position_a, "A", position.toAMeters),
                    Triple(R.id.position_b, "B", position.toBMeters))) {
                val value = meters?.let(::distance) ?: getString(R.string.position_gap_short)
                metric(id, value, if (meters == null) getString(R.string.trail_position_gap, label)
                    else getString(R.string.trail_position_endpoint, label, value))
            }
            val from = when {
                quality.nearTrail(position.fromRouteMeters, accuracy) -> getString(R.string.trail_position_near)
                position.fromRouteMeters < 160.9344 -> getString(R.string.position_feet_short,
                    quality.roundedFeet(position.fromRouteMeters, accuracy))
                else -> getString(R.string.position_miles_short, position.fromRouteMeters / 1609.344)
            }
            metric(R.id.position_from, from, getString(R.string.from_trail_label) + ": " + from)
        }
        if (changed) mapShell.refreshContentHeight()
    }

    private fun openSelectedTrailInMaps() {
        val endpoints = selectedEndpoints ?: return
        val end = endpoints.end
        if (end == null) {
            openMapPoint(endpoints.start)
        } else {
            val choices = layoutInflater.inflate(R.layout.dialog_trail_endpoint, null)
            val dialog = MaterialAlertDialogBuilder(this).setTitle(R.string.open_in_maps)
                .setView(choices).create()
            choices.findViewById<Button>(R.id.open_start_point).setOnClickListener {
                dialog.dismiss()
                openMapPoint(endpoints.start)
            }
            choices.findViewById<Button>(R.id.open_end_point).setOnClickListener {
                dialog.dismiss()
                openMapPoint(end)
            }
            dialog.show()
        }
    }

    private fun openMapPoint(point: TrackPoint) {
        val coordinates = "${point.latitude},${point.longitude}"
        val uri = Uri.parse("geo:$coordinates?q=${Uri.encode(coordinates)}")
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_maps_app, Toast.LENGTH_LONG).show()
        }
    }

    override fun onStart() {
        super.onStart()
        mapView.onStart()
        offline.listeners.add(offlineListener)
        offline.refresh()
        refreshBrowse()
        renderCard()
    }
    override fun onResume() {
        super.onResume()
        mapView.onResume()
        if (getSharedPreferences(SettingsActivity.PREFERENCES, MODE_PRIVATE)
                .getBoolean(SettingsActivity.KEEP_SCREEN_AWAKE, false))
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        resumed = true
        val settings = getSharedPreferences(SettingsActivity.PREFERENCES, MODE_PRIVATE)
        trailMap.setHeadingOffset(settings.getInt(SettingsActivity.HEADING_OFFSET, 0))
        trailMap.setOfflineCoverageVisible(settings.getBoolean(SettingsActivity.SHOW_OFFLINE_COVERAGE, false))
        trailMap.updateOfflineCoverage(offline.allPackages())
        trailMap.resumeCompass()
        refreshLocation()
        speedHandler.removeCallbacks(speedRefresh)
        speedHandler.post(speedRefresh)
    }
    override fun onPause() {
        resumed = false
        trailMap.pauseCompass()
        speedHandler.removeCallbacks(speedRefresh)
        clearSpeed()
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        location.stop()
        mapView.onPause()
        super.onPause()
    }
    override fun onStop() {
        offline.listeners.remove(offlineListener)
        speedHandler.removeCallbacks(offlineRender)
        offlineRenderPending = false
        mapView.onStop()
        super.onStop()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        mapView.onSaveInstanceState(outState)
        trailMap.saveState(outState)
        (selection.selection as? MapSelection.Saved)?.let { outState.putString("selectedTrailId", it.trailId) }
        (selection.selection as? MapSelection.Preview)?.let { outState.putString("previewCatalogId", it.catalogId) }
        outState.putBoolean("permissionRequested", permissionRequested)
    }
    override fun onLowMemory() { super.onLowMemory(); mapView.onLowMemory() }
    override fun onDestroy() {
        speedHandler.removeCallbacks(offlineRender)
        ++browseRequest
        ++trailRequest
        geometryCache.close()
        browseWorker.shutdownNow()
        contextWorker.shutdownNow()
        worker.shutdown()
        location.stop()
        trailMap.destroy()
        mapView.onDestroy()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_PREVIEW_ID = "previewCatalogId"
        private const val ORIENTATION_PREFERENCE = "map_orientation"
    }
}
