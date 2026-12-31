package com.trailrelay.app.trails

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import com.trailrelay.app.trails.community.CatalogEntry
import com.trailrelay.app.trails.community.CommunityClient
import com.trailrelay.app.trails.community.communityTrailId
import com.trailrelay.app.trails.community.toLocalTrail

/** Call on a worker thread. GPX bytes are staged privately, validated, then published atomically. */
class TrailStore(private val context: Context) : SQLiteOpenHelper(context, "trails.db", null, 2) {
    private val geometryDisk = DerivedRouteCache(context.filesDir, report = com.trailrelay.app.Perf::routeCache)
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE trails (
                id TEXT PRIMARY KEY NOT NULL,
                name TEXT NOT NULL,
                description TEXT,
                source TEXT NOT NULL CHECK(source IN ('IMPORTED', 'COMMUNITY')),
                gpx_local_path TEXT NOT NULL UNIQUE,
                distance_meters REAL NOT NULL,
                min_latitude REAL NOT NULL,
                min_longitude REAL NOT NULL,
                max_latitude REAL NOT NULL,
                max_longitude REAL NOT NULL,
                imported_at INTEGER NOT NULL,
                remote_id TEXT,
                UNIQUE(source, remote_id)
            )
        """.trimIndent())
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE trails ADD COLUMN remote_id TEXT")
            db.execSQL("CREATE UNIQUE INDEX trail_remote_identity ON trails(source, remote_id)")
        }
    }

    fun list(): List<Trail> = readableDatabase.query("trails", null, null, null, null, null,
        "imported_at DESC, name COLLATE NOCASE ASC").use { cursor ->
        buildList { while (cursor.moveToNext()) add(cursor.trail()) }
    }

    fun get(id: String): Trail? = readableDatabase.query("trails", null, "id = ?",
        arrayOf(id), null, null, null).use { if (it.moveToFirst()) it.trail() else null }

    fun load(trail: Trail): GpxTrack = File(context.filesDir, trail.gpxLocalPath)
        .inputStream().use(GpxParser::parse)

    /** Validate only when a caller must decide whether local bytes can be used or repaired. */
    fun loadUsableGpx(trail: Trail): GpxTrack? = readUsableGpx(File(context.filesDir, trail.gpxLocalPath))

    fun localGpxSize(trail: Trail): Long? = File(context.filesDir, trail.gpxLocalPath)
        .takeIf(File::isFile)?.length()

    /** Removes the index first; a failed file deletion can then be retried with the same trail. */
    fun removeLocalRoute(trail: Trail): RouteRemovalResult {
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (db.delete("trails", "id = ? AND gpx_local_path = ?",
                    arrayOf(trail.id, trail.gpxLocalPath)) != 1) return RouteRemovalResult.FAILED
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        val removed = removeStoredRouteFile(File(context.filesDir, trail.gpxLocalPath))
        geometryDisk.remove(trail.id)
        return routeRemovalResult(true, removed)
    }

    fun retryRouteFileCleanup(trail: Trail): Boolean =
        get(trail.id) == null && removeStoredRouteFile(File(context.filesDir, trail.gpxLocalPath))

    fun import(uri: Uri, expectedId: String? = null): Trail = importRoute(
        context.filesDir, expectedId, { context.contentResolver.openInputStream(uri) },
        { documentName(uri) }, ::get, { writableDatabase.insertOrThrow("trails", null, it.values()) },
        geometryDisk,
    )

    fun downloadIfMissing(entry: CatalogEntry, repair: Boolean): Trail {
        val existing = get(communityTrailId(entry.id))
        return saveCommunityRoute(context.filesDir, entry, existing, repair, geometryDisk,
            fetch = { CommunityClient.download(entry.gpxUrl, it) }) { trail ->
            val db = writableDatabase
            if (existing == null) db.insertOrThrow("trails", null, trail.values())
            else check(db.update("trails", trail.values(),
                "id = ? AND source = ? AND remote_id = ? AND gpx_local_path = ?",
                arrayOf(existing.id, TrailSource.COMMUNITY.name, entry.id, existing.gpxLocalPath)) == 1)
        }
    }

    private fun Trail.values() = ContentValues().apply {
        put("id", id); put("name", name); put("description", description)
        put("source", source.name); put("gpx_local_path", gpxLocalPath)
        put("distance_meters", distanceMeters)
        put("min_latitude", minLatitude); put("min_longitude", minLongitude)
        put("max_latitude", maxLatitude); put("max_longitude", maxLongitude)
        put("imported_at", importedAt); put("remote_id", remoteId)
    }

    private fun documentName(uri: Uri): String {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME),
            null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        return name?.substringBeforeLast('.')?.trim()?.takeIf { it.isNotEmpty() } ?: "Imported trail"
    }

    private fun Cursor.trail() = Trail(
        getString(getColumnIndexOrThrow("id")), getString(getColumnIndexOrThrow("name")),
        getString(getColumnIndexOrThrow("description")),
        TrailSource.valueOf(getString(getColumnIndexOrThrow("source"))),
        getString(getColumnIndexOrThrow("gpx_local_path")),
        getDouble(getColumnIndexOrThrow("distance_meters")),
        getDouble(getColumnIndexOrThrow("min_latitude")), getDouble(getColumnIndexOrThrow("min_longitude")),
        getDouble(getColumnIndexOrThrow("max_latitude")), getDouble(getColumnIndexOrThrow("max_longitude")),
        getLong(getColumnIndexOrThrow("imported_at")),
        getString(getColumnIndexOrThrow("remote_id")),
    )
}

enum class RouteRemovalResult { COMPLETE, FILE_CLEANUP_FAILED, FAILED }

internal fun routeRemovalResult(metadataRemoved: Boolean, fileRemoved: Boolean): RouteRemovalResult = when {
    !metadataRemoved -> RouteRemovalResult.FAILED
    !fileRemoved -> RouteRemovalResult.FILE_CLEANUP_FAILED
    else -> RouteRemovalResult.COMPLETE
}

internal fun readUsableGpx(file: File): GpxTrack? = if (!file.isFile) null else
    try { file.inputStream().use(GpxParser::parse) } catch (_: Exception) { null }

internal fun removeStoredRouteFile(file: File): Boolean = !file.exists() || file.delete()

private fun stageRoute(
    root: File,
    prefix: String,
    write: (FileOutputStream) -> Unit,
    publish: (File, GpxTrack) -> Trail,
): Trail {
    val directory = File(root, "trails")
    if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create trail storage.")
    val staged = File.createTempFile(prefix, ".tmp", directory)
    try {
        staged.outputStream().use { output ->
            write(output)
            output.fd.sync()
        }
        return publish(staged, staged.inputStream().use(GpxParser::parse))
    } finally {
        staged.delete()
    }
}

/** A targeted reimport must match the original content identity before any file is replaced. */
internal fun importRoute(
    root: File,
    expectedId: String?,
    openDocument: () -> InputStream?,
    documentName: () -> String,
    lookup: (String) -> Trail?,
    insert: (Trail) -> Unit,
    geometryDisk: DerivedRouteCache = DerivedRouteCache(root),
): Trail {
    val digest = MessageDigest.getInstance("SHA-256")
    return stageRoute(root, "import-", write = { output ->
        openDocument()?.use { input ->
            val buffer = ByteArray(8192)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > 32L * 1024 * 1024) throw GpxException("GPX exceeds the 32 MB import limit.")
                digest.update(buffer, 0, count)
                output.write(buffer, 0, count)
            }
        } ?: throw IOException("Cannot open the selected document.")
    }) { staged, track ->
        val id = digest.digest().joinToString("") { "%02x".format(it) }
        if (expectedId != null && id != expectedId) {
            throw GpxException("Choose the original GPX file for this trail.")
        }
        val existing = lookup(id)
        if (expectedId != null && existing?.source != TrailSource.IMPORTED) {
            throw GpxException("This imported trail is no longer saved.")
        }
        if (existing != null && expectedId == null) {
            if (readUsableGpx(File(root, existing.gpxLocalPath)) != null) return@stageRoute existing
            throw GpxException("Open this trail in My Trails and choose Reimport to repair it.")
        }
        val relativePath = existing?.gpxLocalPath ?: "trails/$id.gpx"
        val destination = File(root, relativePath)
        val points = track.segments.flatten()
        val trail = existing ?: Trail(id, track.name ?: documentName(), track.description,
            TrailSource.IMPORTED, relativePath, track.distanceMeters,
            points.minOf { it.latitude }, points.minOf { it.longitude },
            points.maxOf { it.latitude }, points.maxOf { it.longitude }, System.currentTimeMillis())
        if (!staged.renameTo(destination)) throw IOException("Cannot save the GPX file.")
        if (existing == null) {
            try {
                insert(trail)
            } catch (error: Exception) {
                destination.delete()
                throw error
            }
        }
        geometryDisk.write(trail, track)
        trail
    }
}

/** Publish validated bytes under a new path. Only retire the previous file after the index switches. */
internal fun saveCommunityRoute(
    root: File,
    entry: CatalogEntry,
    existing: Trail?,
    repair: Boolean,
    geometryDisk: DerivedRouteCache = DerivedRouteCache(root),
    fetch: (OutputStream) -> Unit,
    publish: (Trail) -> Unit,
): Trail {
    if (existing != null) {
        require(existing.source == TrailSource.COMMUNITY && existing.remoteId == entry.id &&
            existing.id == communityTrailId(entry.id))
        if (readUsableGpx(File(root, existing.gpxLocalPath)) != null) return existing
        check(repair) { "Open this trail in My Trails and choose Repair." }
    } else check(!repair) { "This trail is no longer saved." }
    return stageRoute(root, "community-", fetch) { staged, track ->
        val id = communityTrailId(entry.id)
        // A new filename keeps the previous GPX intact until SQLite commits the replacement.
        val relativePath = "trails/$id-${java.util.UUID.randomUUID()}.gpx"
        val destination = File(root, relativePath)
        val trail = entry.toLocalTrail(track, relativePath, System.currentTimeMillis())
        if (!staged.renameTo(destination)) throw IOException("Cannot save the GPX file.")
        try {
            publish(trail)
        } catch (error: Exception) {
            destination.delete()
            throw error
        }
        existing?.let { File(root, it.gpxLocalPath).delete() }
        geometryDisk.write(trail, track)
        trail
    }
}
