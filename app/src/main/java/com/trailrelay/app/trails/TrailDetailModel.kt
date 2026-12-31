package com.trailrelay.app.trails

import android.app.Application
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.AndroidViewModel
import com.trailrelay.app.trails.community.CatalogEntry
import com.trailrelay.app.trails.community.CommunityClient
import com.trailrelay.app.trails.community.communityTrailId
import java.util.concurrent.Executors

/** Keeps a selected trail and an in-flight route save through Activity recreation. */
class TrailDetailModel(application: Application) : AndroidViewModel(application) {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var cleared = false
    private var initialized = false
    var onChange: (() -> Unit)? = null
    var trail: Trail? = null; private set
    var localUsable = false; private set
    var entry: CatalogEntry? = null; private set
    var loading = true; private set
    val actions get() = trailDetailActions(trail?.source, localUsable, entry != null)
    var saving = false; private set
    var message: String? = null; private set
    private var localId: String? = null
    private var remoteId: String? = null

    fun initialize(id: String?, catalogId: String?) {
        if (initialized) return
        initialized = true
        localId = id
        remoteId = catalogId
    }

    fun refresh() {
        if (!initialized || saving) return
        loading = true
        worker.execute {
            val result = runCatching {
                val saved = TrailStore(getApplication()).use { store ->
                    val trail = store.get(localId ?: remoteId?.let(::communityTrailId).orEmpty())
                    trail to (trail != null && store.loadUsableGpx(trail) != null)
                }
                val remote = saved.first?.remoteId ?: remoteId
                val catalogEntry = remote?.let { id ->
                    CommunityClient(getApplication()).cached()?.firstOrNull { it.id == id }
                }
                saved to catalogEntry
            }
            post {
                loading = false
                result.onSuccess { (saved, catalogEntry) ->
                    trail = saved.first
                    localUsable = saved.second
                    entry = catalogEntry
                    message = when {
                        trail == null && catalogEntry == null -> "This trail is no longer available. Return to the list and try again."
                        trail != null && !localUsable && trail?.source == TrailSource.COMMUNITY && catalogEntry != null ->
                            "Saved GPX is missing or invalid. Choose Repair to download a fresh copy."
                        trail != null && !localUsable && trail?.source == TrailSource.COMMUNITY ->
                            "Saved GPX is missing or invalid. Open Community to refresh its catalog and repair this route."
                        trail != null && !localUsable -> "Saved GPX is missing or invalid. Choose Reimport and select the original GPX file."
                        else -> null
                    }
                }.onFailure { message = "Unable to load trail details. Try reopening this trail." }
            }
        }
    }

    fun download() {
        val selected = entry ?: return
        val action = actions.primary
        if (loading || action !in listOf(RouteAction.REPAIR, RouteAction.DOWNLOAD)) return
        save("Download failed") { it.downloadIfMissing(selected, repair = action == RouteAction.REPAIR) }
    }

    fun reimport(uri: Uri) {
        val id = localId ?: return
        save("Reimport failed") { it.import(uri, expectedId = id) }
    }

    private fun save(failure: String, operation: (TrailStore) -> Trail) {
        if (saving) return
        saving = true
        message = null
        onChange?.invoke()
        worker.execute {
            val result = runCatching { TrailStore(getApplication()).use(operation) }
            post {
                loading = false
                saving = false
                result.onSuccess { trail = it; localUsable = true; message = "Saved in My Trails." }
                    .onFailure { message = "$failure: ${it.message ?: "Check the file and storage space."}" }
            }
        }
    }

    private fun post(action: () -> Unit) = main.post { if (!cleared) { action(); onChange?.invoke() } }
    override fun onCleared() { cleared = true; onChange = null; worker.shutdown() }
}
