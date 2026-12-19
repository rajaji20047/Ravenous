package com.ravenous.browser

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.UUID

object TorrentStorage {
    private val accessCallbacks = mutableListOf<(Boolean) -> Unit>()
    private var requestingAccess = false

    fun root(): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ravenous/torrents")

    fun folder(id: String): File = File(root(), id)

    private fun legacyFolder(context: Context, id: String): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        return File(base, "Torrents/$id")
    }

    fun savedFolder(context: Context, id: String, saved: String): File {
        val legacy = legacyFolder(context, id)
        val candidate = if (saved.isBlank()) legacy else File(saved)
        val allowed = listOf(legacy.canonicalFile, folder(id).canonicalFile)
        require(allowed.contains(candidate.canonicalFile)) { "Unknown torrent directory." }
        return candidate
    }

    fun hasAccess(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun requestAccess(activity: ComponentActivity, callback: (Boolean) -> Unit) {
        accessCallbacks.add(callback)
        if (requestingAccess) return
        requestingAccess = true
        Toast.makeText(
            activity,
            "Allow file access to save torrents in Download/ravenous/torrents.",
            Toast.LENGTH_LONG
        ).show()

        val key = "torrent-storage-${UUID.randomUUID()}"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            lateinit var launcher: ActivityResultLauncher<Intent>
            launcher = activity.activityResultRegistry.register(
                key,
                ActivityResultContracts.StartActivityForResult()
            ) {
                launcher.unregister()
                finishRequest(activity, hasAccess(activity))
            }
            val pkgUri = Uri.parse("package:${activity.packageName}")
            val appIntent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkgUri)
            val result = runCatching { launcher.launch(appIntent) }
                .recoverCatching {
                    launcher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
            if (result.isFailure) {
                launcher.unregister()
                finishRequest(activity, false)
            }
        } else {
            lateinit var launcher: ActivityResultLauncher<String>
            launcher = activity.activityResultRegistry.register(
                key,
                ActivityResultContracts.RequestPermission()
            ) { granted ->
                launcher.unregister()
                finishRequest(activity, granted)
            }
            launcher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    private fun finishRequest(activity: ComponentActivity, granted: Boolean) {
        if (!granted) {
            Toast.makeText(
                activity,
                "Shared torrent storage was not allowed.",
                Toast.LENGTH_LONG
            ).show()
        }
        val callbacks = accessCallbacks.toList()
        accessCallbacks.clear()
        requestingAccess = false
        callbacks.forEach { it(granted) }
    }

    fun moveDirectory(
        source: File,
        destination: File,
        rename: (File, File) -> Boolean = { from, to -> from.renameTo(to) }
    ): Boolean {
        if (source.canonicalFile == destination.canonicalFile) return false
        val parent = destination.parentFile ?: error("Invalid torrent folder.")
        require(parent.mkdirs() || parent.isDirectory) {
            "Could not create the public torrent folder."
        }
        if (!source.exists()) {
            require(destination.mkdirs() || destination.isDirectory) {
                "Could not create the torrent folder."
            }
            return false
        }
        require(source.isDirectory) { "Invalid original torrent folder." }
        if (destination.exists()) {
            require(sameContents(source, destination)) {
                "The destination torrent folder already exists with different files."
            }
            return true
        }
        if (rename(source, destination)) return false

        val temp = File(parent, ".${destination.name}.migrating")
        if (temp.exists()) {
            require(temp.deleteRecursively()) { "Could not clear the incomplete migration." }
        }
        try {
            source.copyRecursively(temp, overwrite = false)
            require(sameContents(source, temp)) { "Could not verify the copied torrent files." }
            require(temp.renameTo(destination)) { "Could not finalize the public torrent folder." }
            return true
        } catch (t: Throwable) {
            temp.deleteRecursively()
            throw t
        }
    }

    private fun sameContents(a: File, b: File): Boolean {
        if (!b.isDirectory) return false
        fun entries(root: File): Set<String> =
            root.walkTopDown().map { it.relativeTo(root).path }.toSet()
        if (entries(a) != entries(b)) return false
        return a.walkTopDown().all { file ->
            val other = File(b, file.relativeTo(a).path)
            when {
                file.isDirectory -> other.isDirectory
                file.isFile && other.isFile ->
                    file.length() == other.length() && digest(file).contentEquals(digest(other))
                else -> false
            }
        }
    }

    private fun digest(file: File): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).buffered().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                md.update(buffer, 0, read)
            }
        }
        return md.digest()
    }
}
