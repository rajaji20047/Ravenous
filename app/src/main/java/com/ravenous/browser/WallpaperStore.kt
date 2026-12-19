package com.ravenous.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

object WallpaperStore {
    private const val PREFS_NAME = "ravenous_settings"
    private const val KEY_WALLPAPER_FILE = "wallpaper_file"
    private const val FILE_PREFIX = "home-wallpaper-"
    private const val MAX_BYTES = 40L * 1024L * 1024L
    private const val MAX_DIMENSION = 2048

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun importImage(context: Context, uri: Uri, done: (Boolean) -> Unit) {
        val appContext = context.applicationContext
        worker.execute {
            var success = false
            val tempSource = File.createTempFile("wallpaper-source-", ".tmp", appContext.cacheDir)
            var tempDest: File? = null
            try {
                val input = appContext.contentResolver.openInputStream(uri)
                    ?: throw IllegalArgumentException("Required value was null.")
                input.use { stream ->
                    FileOutputStream(tempSource).use { out ->
                        val buffer = ByteArray(8192)
                        var total = 0L
                        while (true) {
                            val read = stream.read(buffer)
                            if (read < 0) break
                            total += read
                            require(total <= MAX_BYTES) { "Image too large" }
                            out.write(buffer, 0, read)
                        }
                    }
                }

                val bitmap = decode(tempSource)
                try {
                    val dest = File.createTempFile(FILE_PREFIX, ".png", appContext.filesDir)
                    tempDest = dest
                    FileOutputStream(dest).use { out ->
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
                    }
                    val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    val previous = prefs.getString(KEY_WALLPAPER_FILE, null)
                    check(prefs.edit().putString(KEY_WALLPAPER_FILE, dest.name).commit())
                    if (previous != null && previous.startsWith(FILE_PREFIX) && !previous.contains('/')) {
                        File(appContext.filesDir, previous).delete()
                    }
                    tempDest = null
                    success = true
                } finally {
                    bitmap.recycle()
                }
            } catch (_: Exception) {
                tempDest?.delete()
            } finally {
                tempSource.delete()
            }
            main.post { done(success) }
        }
    }

    fun load(context: Context, name: String, done: (Bitmap?) -> Unit) {
        val appContext = context.applicationContext
        worker.execute {
            val bitmap = try {
                require(name.startsWith(FILE_PREFIX) && !name.contains('/'))
                BitmapFactory.decodeFile(File(appContext.filesDir, name).absolutePath)
            } catch (_: Exception) {
                null
            }
            main.post { done(bitmap) }
        }
    }

    private fun decode(file: File): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                val maxSide = max(info.size.width, info.size.height)
                val scale = min(1.0, MAX_DIMENSION.toDouble() / maxSide.toDouble())
                val w = max(1, (info.size.width * scale).toInt())
                val h = max(1, (info.size.height * scale).toInt())
                decoder.setTargetSize(w, h)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0)

        val opts = BitmapFactory.Options()
        while (max(bounds.outWidth, bounds.outHeight) / opts.inSampleSize > MAX_DIMENSION) {
            opts.inSampleSize *= 2
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, opts)
            ?: throw IllegalArgumentException("Required value was null.")
        val matrix = Matrix()
        val orientation = ExifInterface(file.absolutePath)
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        }
        if (matrix.isIdentity) return decoded
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) decoded.recycle()
        return rotated
    }
}
