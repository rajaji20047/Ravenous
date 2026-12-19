package com.ravenous.browser

import android.app.DownloadManager
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.webkit.URLUtil
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class BrowserDownloads(context: Context) {
    data class Item(
        val id: Long,
        val title: String,
        val status: Int,
        val bytes: Long,
        val total: Long,
        val reason: Int,
        val source: String = "",
        val modified: Long = System.currentTimeMillis()
    )

    private val app: Context = context.applicationContext
    private val manager: DownloadManager = app.getSystemService(DownloadManager::class.java)
    private val prefs: SharedPreferences = app.getSharedPreferences("ravenous_settings", Context.MODE_PRIVATE)

    fun enqueue(
        url: String,
        disposition: String? = null,
        mime: String? = null,
        location: String = prefs.getString("download_location", "public") ?: "public"
    ): Long {
        synchronized(queueLock) {
            val uri = Uri.parse(url)
            require(uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank()) {
                "Only HTTP and HTTPS download links are supported"
            }
            val queue = pending()
            val parallel = prefs.getBoolean("download_parallel", true)
            if (!parallel && (hasActiveTransfer() || queue.length() > 0)) {
                val id = -(System.currentTimeMillis() + queue.length())
                val entry = JSONObject()
                    .put("id", id)
                    .put("url", url)
                    .put("location", location)
                    .put("disposition", disposition)
                    .put("mime", mime)
                    .put("title", fileName(url, disposition, mime))
                queue.put(entry)
                prefs.edit().putString("download_queue", queue.toString()).apply()
                startQueued()
                return id
            }
            return enqueueNow(url, disposition, mime, location)
        }
    }

    fun startQueued() {
        synchronized(queueLock) {
            val parallel = prefs.getBoolean("download_parallel", true)
            if (!parallel && hasActiveTransfer()) return
            var queue = pending()
            while (queue.length() > 0) {
                val first = queue.getJSONObject(0)
                val result = runCatching {
                    enqueueNow(
                        first.getString("url"),
                        first.optString("disposition").takeIf { it.isNotBlank() },
                        first.optString("mime").takeIf { it.isNotBlank() },
                        first.optString("location", "public")
                    )
                }
                if (result.isFailure) return
                val nextQueue = JSONArray()
                for (i in 1 until queue.length()) {
                    nextQueue.put(queue.getJSONObject(i))
                }
                prefs.edit().putString("download_queue", nextQueue.toString()).apply()
                if (!parallel) return
                queue = nextQueue
            }
        }
    }

    fun list(): List<Item> {
        synchronized(queueLock) {
            startQueued()
            val queue = pending()
            val queued = (0 until queue.length()).map { i ->
                val obj = queue.getJSONObject(i)
                val id = obj.getLong("id")
                Item(
                    id = id,
                    title = obj.getString("title"),
                    status = DownloadManager.STATUS_PENDING,
                    bytes = 0L,
                    total = -1L,
                    reason = 0,
                    source = obj.getString("url"),
                    modified = -id
                )
            }.reversed()
            return queued + activeItems()
        }
    }

    fun cancel(id: Long) {
        synchronized(queueLock) {
            if (id < 0L) {
                val queue = pending()
                val nextQueue = JSONArray()
                for (i in 0 until queue.length()) {
                    val obj = queue.getJSONObject(i)
                    if (obj.getLong("id") != id) nextQueue.put(obj)
                }
                prefs.edit().putString("download_queue", nextQueue.toString()).apply()
            } else {
                val meta = metadata(id)
                val path = meta.optString("path").takeIf { it.isNotBlank() }
                if (path != null) {
                    val file = File(path)
                    if (file.exists()) {
                        check(file.delete()) { "Could not delete file" }
                    }
                }
                val uri = meta.optString("uri").takeIf { it.isNotBlank() }
                if (uri != null) {
                    app.contentResolver.delete(Uri.parse(uri), null, null)
                }
                manager.remove(id)
                prefs.edit().remove("download_file_$id").apply()
                val ids = (prefs.getStringSet("download_ids", emptySet()) ?: emptySet()).toMutableSet()
                ids.remove(id.toString())
                prefs.edit().putStringSet("download_ids", ids).apply()
            }
            startQueued()
        }
    }

    fun rename(id: Long, name: String) {
        synchronized(queueLock) {
            require(
                name.isNotBlank() &&
                    name != "." &&
                    name != ".." &&
                    name.length <= 160 &&
                    !Regex("[\\\\/:*?\"<>|\\p{Cntrl}]").containsMatchIn(name)
            ) { "Enter a valid file name" }

            val meta = metadata(id)
            if (meta.optString("title") == name) return

            var uriStr = meta.optString("uri")
            var pathStr = meta.optString("path")

            if (uriStr.isBlank() && pathStr.isBlank()) {
                val query = DownloadManager.Query().setFilterById(id)
                manager.query(query)?.use { cursor ->
                    if (!cursor.moveToFirst() ||
                        cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) !=
                        DownloadManager.STATUS_SUCCESSFUL
                    ) {
                        error("Download is not complete")
                    }
                    val mpCol = cursor.getColumnIndex(DownloadManager.COLUMN_MEDIAPROVIDER_URI)
                    if (mpCol >= 0) {
                        uriStr = cursor.getString(mpCol) ?: ""
                    }
                    val localUri = cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI))
                    pathStr = Uri.parse(localUri).path ?: ""
                }
            }

            if (uriStr.isNotBlank()) {
                val values = ContentValues().apply {
                    put("_display_name", name)
                }
                val updated = app.contentResolver.update(Uri.parse(uriStr), values, null, null)
                check(updated == 1) { "Could not rename this file" }
                meta.put("uri", uriStr).remove("path")
            } else {
                val src = File(pathStr)
                val appDir = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.canonicalFile
                check(appDir != null && src.canonicalFile.parentFile == appDir) {
                    "File cannot be renamed in this location"
                }
                val dest = File(src.parentFile, name)
                check(!dest.exists()) { "A file with this name already exists" }
                check(src.renameTo(dest)) { "Could not rename this file" }
                meta.put("path", dest.absolutePath)
            }

            meta.put("title", name)
            prefs.edit().putString("download_file_$id", meta.toString()).commit()
        }
    }

    fun openIntent(id: Long): Intent {
        val uri = fileUri(id)
        val mime = manager.getMimeTypeForDownloadedFile(id) ?: "application/octet-stream"
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun shareIntent(id: Long): Intent {
        val uri = fileUri(id)
        val mime = manager.getMimeTypeForDownloadedFile(id) ?: "application/octet-stream"
        return Intent(Intent.ACTION_SEND)
            .setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .apply {
                clipData = ClipData.newRawUri("Download", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
    }

    private fun enqueueNow(
        url: String,
        disposition: String?,
        mime: String?,
        location: String
    ): Long {
        val cleanName = fileName(url, disposition, mime)
        val filePart = "${System.currentTimeMillis()}-$cleanName"
        val visibility = if (prefs.getBoolean("download_progress_notifications", true)) {
            DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
        } else {
            DownloadManager.Request.VISIBILITY_HIDDEN
        }
        val wifiOnly = prefs.getBoolean("download_wifi_only", false)
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(cleanName)
            .setNotificationVisibility(visibility)
            .setAllowedOverMetered(!wifiOnly)
            .setAllowedOverRoaming(false)
        if (wifiOnly) {
            request.setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI)
        }
        if (!mime.isNullOrBlank()) {
            request.setMimeType(mime.substringBefore(';'))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && location != "app") {
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Ravenous/$filePart")
        } else {
            request.setDestinationInExternalFilesDir(app, Environment.DIRECTORY_DOWNLOADS, filePart)
        }
        val id = manager.enqueue(request)
        val ids = (prefs.getStringSet("download_ids", emptySet()) ?: emptySet()).toMutableSet()
        ids.add(id.toString())
        prefs.edit().putStringSet("download_ids", ids).apply()
        return id
    }

    private fun activeItems(): List<Item> {
        val ids = (prefs.getStringSet("download_ids", emptySet()) ?: emptySet())
            .mapNotNull { it.toLongOrNull() }
        if (ids.isEmpty()) return emptyList()
        val items = mutableListOf<Item>()
        val query = DownloadManager.Query().setFilterById(*ids.toLongArray())
        manager.query(query)?.use { cursor ->
            fun number(col: String): Long = cursor.getLong(cursor.getColumnIndexOrThrow(col))
            while (cursor.moveToNext()) {
                val id = number(DownloadManager.COLUMN_ID)
                val title = metadata(id).optString("title").ifBlank {
                    cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)) ?: "Download"
                }
                items.add(
                    Item(
                        id = id,
                        title = title,
                        status = number(DownloadManager.COLUMN_STATUS).toInt(),
                        bytes = number(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR),
                        total = number(DownloadManager.COLUMN_TOTAL_SIZE_BYTES),
                        reason = number(DownloadManager.COLUMN_REASON).toInt(),
                        source = cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_URI)) ?: "",
                        modified = number(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP)
                    )
                )
            }
        }
        return items.sortedByDescending { it.id }
    }

    private fun hasActiveTransfer(): Boolean =
        activeItems().any {
            it.status != DownloadManager.STATUS_SUCCESSFUL &&
                it.status != DownloadManager.STATUS_FAILED
        }

    private fun fileUri(id: Long): Uri {
        val meta = metadata(id)
        val uriStr = meta.optString("uri").takeIf { it.isNotBlank() }
        if (uriStr != null) return Uri.parse(uriStr)
        val pathStr = meta.optString("path").takeIf { it.isNotBlank() }
        if (pathStr != null) {
            return FileProvider.getUriForFile(app, "${app.packageName}.downloadfiles", File(pathStr))
        }
        return manager.getUriForDownloadedFile(id) ?: error("File is no longer available")
    }

    private fun fileName(url: String, disposition: String?, mime: String?): String {
        val guessed = URLUtil.guessFileName(url, disposition, mime)
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .take(160)
        return guessed.ifBlank { "download" }
    }

    private fun metadata(id: Long): JSONObject =
        runCatching { JSONObject(prefs.getString("download_file_$id", "{}") ?: "{}") }
            .getOrElse { JSONObject() }

    private fun pending(): JSONArray =
        runCatching { JSONArray(prefs.getString("download_queue", "[]")) }
            .getOrElse { JSONArray() }

    companion object {
        private val queueLock = Any()
    }
}
