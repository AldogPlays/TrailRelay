package com.trailrelay.app.offline

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.trailrelay.app.map.MapMode
import com.trailrelay.app.trails.Trail
import com.trailrelay.app.trails.TrailStore
import org.maplibre.android.offline.*
import java.util.concurrent.Executors

/** Main-thread owner using only application context. Activities subscribe; they never own downloads. */
class OfflineDownloads private constructor(context: Context) {
    class Package(val region: OfflineRegion, val metadata: OfflineMetadata?, val retiredHybrid: Boolean = false) {
        // Keep retired maps identifiable in Storage without offering them as current coverage.
        val currentMetadata = metadata?.takeUnless { retiredHybrid }
        var status: OfflineRegionStatus? = null
        internal val progress = RegionProgress(currentMetadata != null)
        val deleting get() = progress.decision.state == OfflineOperationState.DELETING
        val complete get() = progress.decision.state == OfflineOperationState.COMPLETE
    }

    internal data class Control(val key: OfflineKey?, val item: Package?, val decision: OfflineDecision)

    private val appContext = context.applicationContext
    private val debugLogging = (appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    private val manager = OfflineManager.getInstance(appContext)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val prepareWorker = Executors.newSingleThreadExecutor()
    private val packages = mutableListOf<Package>()
    private val attempts = OfflineAttempts()
    private var libraryRevision = 0
    val listeners = mutableSetOf<() -> Unit>()
    var loaded = false
        private set
    var loadError: String? = null
        private set
    private var loading = false

    init { reload() }

    fun allPackages(): List<Package> = packages.sortedWith(compareByDescending<Package> { it.metadata?.createdAt ?: 0L }
        .thenBy { it.region.id })
    fun packageFor(id: String, mode: MapMode): Package? = packages.filter { it.currentMetadata?.belongsTo(id, mode) == true }
        .sortedWith(compareByDescending<Package> { it.complete }.thenByDescending { it.metadata?.createdAt ?: 0L })
        .firstOrNull()
    internal fun control(id: String, mode: MapMode, routeAvailable: Boolean = false): Control =
        control(OfflineKey(id, mode), packageFor(id, mode), routeAvailable)

    internal fun control(item: Package): Control =
        control(item.currentMetadata?.let { OfflineKey(it.trailId, it.mapType) }, item, false)

    private fun control(key: OfflineKey?, item: Package?, routeAvailable: Boolean) =
        Control(key, item, attempts.decision(key, routeAvailable, loaded, loadError, item?.progress))

    /** A delayed tap must never dispatch a different action from the one rendered. */
    internal fun perform(shown: Control, trail: Trail? = null, manage: () -> Unit = {}) {
        val item = shown.item
        val key = shown.key
        if (item != null && item !in packages) return
        if (item == null && (key == null || packageFor(key.trailId, key.mode) != null)) return
        val current = control(key, item, trail != null && trail.id == key?.trailId)
        val action = shown.decision.action ?: return
        if (current.decision.action != action) return
        when (action) {
            OfflineAction.DOWNLOAD, OfflineAction.RETRY -> if (trail != null && key != null) start(trail, key)
            OfflineAction.MANAGE -> manage()
            OfflineAction.PAUSE, OfflineAction.RESUME -> if (item != null && item.progress.begin(action)) {
                if (action == OfflineAction.PAUSE) pause(item) else activate(item)
            }
        }
    }

    private fun changed() = listeners.toList().forEach { it() }

    fun reload() {
        if (loading) return
        loading = true
        val revision = libraryRevision
        val callback = object : OfflineManager.ListOfflineRegionsCallback {
            private fun retryStaleList(): Boolean {
                if (revision == libraryRevision) return false
                loading = false
                reload()
                return true
            }

            override fun onList(offlineRegions: Array<OfflineRegion>?) {
                // A list started before creation/deletion can omit a new region or resurrect a removed one.
                if (retryStaleList()) return
                loadError = null
                val presentIds = offlineRegions.orEmpty().map { it.id }.toSet()
                val staleIds = staleRegionIds(packages.map { it.region.id }.toSet(), presentIds)
                packages.removeAll { it.region.id in staleIds && !it.deleting }
                offlineRegions.orEmpty().forEach { region ->
                    val existing = packages.firstOrNull { it.region.id == region.id }
                    if (existing != null) {
                        if (!existing.deleting) queryStatus(existing)
                        return@forEach
                    }
                    val metadata = OfflineMetadata.decode(region.metadata)
                    val definition = region.definition
                    val style = metadata?.identifyStyle(definition.styleURL) ?: OfflineStyle.UNKNOWN
                    if (metadata == null || definition !is OfflineTilePyramidRegionDefinition &&
                        definition !is OfflineGeometryRegionDefinition ||
                        style == OfflineStyle.UNKNOWN ||
                        definition.minZoom != metadata.minZoom.toDouble() ||
                        definition.maxZoom != metadata.maxZoom.toDouble()) {
                        Log.w(TAG, "Unrecognized region ${region.id}: missing, incompatible or corrupt metadata/definition")
                        queryStatus(attach(region, null))
                    } else queryStatus(attach(region, metadata, style == OfflineStyle.RETIRED_HYBRID))
                }
                loading = false
                loaded = true
                changed()
            }
            override fun onError(error: String) {
                if (retryStaleList()) return
                Log.e(TAG, "Listing offline regions: $error")
                loading = false
                loadError = "Unable to read saved offline maps. Try again."
                changed()
            }
        }
        try {
            manager.listOfflineRegions(callback)
        } catch (error: RuntimeException) {
            callback.onError(error.toString())
        }
    }

    /** Query persistent native status again when returning to the screen. */
    fun refresh() = reload()

    private fun attach(region: OfflineRegion, metadata: OfflineMetadata?, retiredHybrid: Boolean = false): Package {
        val item = Package(region, metadata, retiredHybrid)
        packages.add(item)
        observe(item)
        return item
    }

    private fun observe(item: Package) {
        val generation = item.progress.observerGeneration
        item.region.setObserver(object : OfflineRegion.OfflineRegionObserver {
            override fun onStatusChanged(status: OfflineRegionStatus) {
                if (item.progress.acceptsObserver(generation)) receiveStatus(item, status)
            }

            override fun onError(error: OfflineRegionError) {
                if (!item.progress.acceptsObserver(generation)) return
                fail(item, "Download stopped. Check your connection and free storage, then resume.",
                    "${error.reason}: ${error.message}")
            }
            override fun mapboxTileCountLimitExceeded(limit: Long) {
                if (!item.progress.acceptsObserver(generation)) return
                fail(item, "Offline tile limit reached. Remove an offline map before resuming.", "Tile limit: $limit")
            }
        })
        Log.d(TAG, "Observer attached: region ${item.region.id}")
    }

    private fun queryStatus(item: Package) {
        val revision = item.progress.revision
        val callback = object : OfflineRegion.OfflineRegionStatusCallback {
            override fun onStatus(status: OfflineRegionStatus?) {
                if (status == null) onError("Native status was null")
                else receiveStatus(item, status, revision)
            }

            override fun onError(error: String?) {
                if (revision != item.progress.revision) return
                fail(item, "Unable to read download progress. Reopen this screen to retry.", error ?: "Unknown status error",
                    readFailure = true)
            }
        }
        try {
            item.region.getStatus(callback)
        } catch (error: RuntimeException) {
            callback.onError(error.toString())
        }
    }

    private fun receiveStatus(item: Package, status: OfflineRegionStatus, revision: Long? = null) {
        if (item !in packages) return
        val active = status.downloadState == OfflineRegion.STATE_ACTIVE
        val complete = status.isComplete && offlineComplete(status.completedResourceCount,
            status.requiredResourceCount, status.isRequiredResourceCountPrecise)
        if (!item.progress.report(active, complete, revision)) {
            // Confirm an unexpected native stop before exposing Resume.
            if (revision == null && !active && item.progress.decision.state == OfflineOperationState.DOWNLOADING) {
                queryStatus(item)
            }
            return
        }
        item.status = status
        if (debugLogging) Log.d(TAG, "Region ${item.region.id}: ${item.progress.decision.state}, " +
            "resources=${status.completedResourceCount}/${status.requiredResourceCount}")
        if (complete) {
            Log.i(TAG, "Complete: trail ${item.metadata?.trailId}, region ${item.region.id}, " +
                "${status.completedTileCount} tiles, ${status.completedResourceSize} bytes")
            stopNative(item)
        }
        changed()
    }

    private fun stopNative(item: Package) {
        try {
            item.region.setDownloadState(OfflineRegion.STATE_INACTIVE)
        } catch (error: RuntimeException) {
            Log.e(TAG, "Stopping region ${item.region.id}", error)
        }
    }

    private fun fail(item: Package, message: String, technical: String, readFailure: Boolean = false) {
        if (item !in packages || item.deleting || item.complete) return
        Log.e(TAG, "${item.metadata?.mapType?.id} trail ${item.metadata?.trailId}, " +
            "region ${item.region.id}: $technical")
        val feedback = when {
            readFailure -> message
            item.retiredHybrid -> "The original Hybrid service has retired."
            item.metadata == null -> "Unable to continue the operation on this unrecognized region."
            else -> message
        }
        item.progress.fail(feedback, readFailure)
        stopNative(item)
        changed()
    }

    private fun start(trail: Trail, identity: OfflineKey) {
        attempts.begin(identity)
        changed()
        prepareWorker.execute {
            val prepared = runCatching {
                val track = TrailStore(appContext).use { it.load(trail) }
                OfflineCorridor.build(track, identity.mode)
            }
            mainHandler.post {
                prepared.onSuccess { corridor -> createRegion(trail, identity, corridor) }
                    .onFailure { error ->
                        Log.w(TAG, "Offline preflight rejected trail ${trail.id}", error)
                        attempts.fail(identity, if (error is IllegalArgumentException)
                            error.message ?: "Invalid trail area." else
                            "Unable to prepare offline coverage from the saved route.")
                        changed()
                    }
            }
        }
    }

    private fun createRegion(trail: Trail, identity: OfflineKey,
        corridor: OfflineCorridor.Result) {
        val mode = identity.mode
        val metadata = OfflineMetadata(trail.id, trail.name, System.currentTimeMillis(), mapType = mode)
        Log.i(TAG, "Creating ${mode.id} corridor for trail ${trail.id}: " +
            "${corridor.samples} samples, up to ${corridor.estimatedTiles} estimated tiles")
        try {
            // Use the same bundled style and 1x raster URLs for display and offline coverage.
            val definition = OfflineGeometryRegionDefinition(mode.styleUri, corridor.geometry,
                OfflineCoverage.MIN_ZOOM.toDouble(), OfflineCoverage.MAX_ZOOM.toDouble(), 1f)
            manager.createOfflineRegion(definition, metadata.encode(), object : OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(offlineRegion: OfflineRegion) {
                    libraryRevision++
                    val item = packages.firstOrNull { it.region.id == offlineRegion.id } ?: attach(offlineRegion, metadata)
                    attempts.created(identity, item.progress)
                    activate(item)
                }
                override fun onError(error: String) = creationFailed(identity, error)
            })
        } catch (error: RuntimeException) {
            creationFailed(identity, error.toString())
        }
    }

    private fun creationFailed(id: OfflineKey, error: String) {
        Log.e(TAG, "Creating region for $id: $error")
        attempts.fail(id, "Unable to create offline coverage. Check free storage and try again.")
        changed()
    }

    private fun activate(item: Package) {
        val metadata = item.currentMetadata ?: return
        try {
            observe(item)
            activateOfflineRegion(item.complete, metadata.mapType,
                readAsset = { path -> appContext.assets.open(path).use { it.readBytes() } },
                cacheResource = { uri, bytes ->
                    manager.putResourceWithUrl(uri, bytes, 0, 0, null, false)
                    Log.d(TAG, "Bundled style queued in MapLibre cache: $uri, ${bytes.size} bytes")
                },
                activate = {
                    item.region.setDownloadState(OfflineRegion.STATE_ACTIVE)
                    Log.i(TAG, "Requested STATE_ACTIVE: ${metadata.mapType.id} trail " +
                        "${metadata.trailId}, region ${item.region.id}")
                },
                requestStatus = { confirmTransition(item) })
        } catch (error: Exception) {
            fail(item, "Unable to start offline download. Tap Resume Download to try again.", error.toString())
        }
        changed()
    }

    private fun pause(item: Package) {
        try {
            item.region.setDownloadState(OfflineRegion.STATE_INACTIVE)
            confirmTransition(item)
        } catch (error: RuntimeException) {
            fail(item, "Unable to pause the download. Try resuming it.", error.toString())
        }
        changed()
    }

    private fun confirmTransition(item: Package) {
        val revision = item.progress.revision
        queryStatus(item)
        // A first read can still report the previous state. Paused regions may
        // deliver no observer event, so request a fresh read and bound the wait.
        mainHandler.postDelayed({
            if (item in packages && item.progress.awaitingConfirmation(revision)) queryStatus(item)
        }, 1_000L)
        mainHandler.postDelayed({
            if (item in packages && item.progress.awaitingConfirmation(revision)) {
                fail(item, "Download change was not confirmed. Tap Resume Download to try again.", "State timeout")
            }
        }, 10_000L)
    }

    internal fun delete(item: Package) {
        if (item !in packages || !control(item).decision.canRemove || !item.progress.beginRemoval()) return
        changed()
        val callback = object : OfflineRegion.OfflineRegionDeleteCallback {
            override fun onDelete() {
                libraryRevision++
                packages.remove(item)
                changed()
            }
            override fun onError(error: String) {
                Log.e(TAG, "Deleting region ${item.region.id}: $error")
                item.progress.fail("Unable to remove offline coverage. Try again.")
                changed()
                reload() // A region removed elsewhere may already be absent.
            }
        }
        try {
            item.region.setDownloadState(OfflineRegion.STATE_INACTIVE)
            item.region.delete(callback)
        } catch (error: RuntimeException) {
            callback.onError(error.toString())
        }
    }

    companion object {
        private const val TAG = "TrailRelayOffline"
        private var instance: OfflineDownloads? = null
        fun get(context: Context): OfflineDownloads = instance ?: OfflineDownloads(context.applicationContext).also { instance = it }
    }
}
