package site.learnfastacademy.app.core.util

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.util.Locale

object Files {
    fun offlineDir(ctx: Context, kind: String): File = File(ctx.filesDir, "offline/$kind").apply { mkdirs() }
    fun captureDir(ctx: Context): File = File(ctx.cacheDir, "captures").apply { mkdirs() }
    fun exportDir(ctx: Context): File = File(ctx.cacheDir, "exports").apply { mkdirs() }
    fun pdfCacheDir(ctx: Context): File = File(ctx.cacheDir, "pdf").apply { mkdirs() }
    fun submissionDir(ctx: Context): File = File(ctx.filesDir, "submissions").apply { mkdirs() }

    fun freeBytes(dir: File): Long = StatFs(dir.absolutePath).availableBytes

    /** Keep a 100 MB safety margin so the phone never runs completely out of space. */
    fun hasSpaceFor(dir: File, bytes: Long): Boolean = freeBytes(dir) > bytes + 100L * 1024 * 1024

    fun displayName(cr: ContentResolver, uri: Uri): String =
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment ?: "file"

    fun size(cr: ContentResolver, uri: Uri): Long =
        cr.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        } ?: if (uri.scheme == "file") File(uri.path!!).length() else -1L

    fun mime(cr: ContentResolver, uri: Uri, name: String): String =
        cr.getType(uri) ?: MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase(Locale.ROOT)) ?: "application/octet-stream"

    fun copyToFile(cr: ContentResolver, uri: Uri, dest: File): File {
        cr.openInputStream(uri)!!.use { input -> dest.outputStream().use { input.copyTo(it) } }
        return dest
    }

    /**
     * Downscale + JPEG-compress a photographed notebook page before upload
     * (≈ 300–600 KB instead of 4–8 MB): readable handwriting, cheap on mobile data.
     */
    fun compressImage(src: File, dest: File, maxSide: Int = 2000, quality: Int = 82): File {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(src.absolutePath, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide * 2) sample *= 2
        val bmp = BitmapFactory.decodeFile(src.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return src.copyTo(dest, overwrite = true)
        val rotated = applyExifRotation(src, bmp)
        val scale = maxSide.toFloat() / maxOf(rotated.width, rotated.height)
        val out = if (scale < 1f) Bitmap.createScaledBitmap(rotated, (rotated.width * scale).toInt(), (rotated.height * scale).toInt(), true) else rotated
        dest.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, quality, it) }
        return dest
    }

    private fun applyExifRotation(src: File, bmp: Bitmap): Bitmap {
        val deg = when (runCatching { ExifInterface(src).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        return if (deg == 0f) bmp else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg) }, true)
    }

    /** Rotate + crop (fractions 0..1 of each edge) for the in-app page editor. */
    fun editImage(src: File, dest: File, rotationDeg: Int, cropLeft: Float, cropTop: Float, cropRight: Float, cropBottom: Float): File {
        val bmp = BitmapFactory.decodeFile(src.absolutePath) ?: return src
        val r = if (rotationDeg % 360 == 0) bmp else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotationDeg.toFloat()) }, true)
        val x = (r.width * cropLeft).toInt().coerceIn(0, r.width - 1)
        val y = (r.height * cropTop).toInt().coerceIn(0, r.height - 1)
        val w = (r.width * (1f - cropLeft - cropRight)).toInt().coerceIn(1, r.width - x)
        val h = (r.height * (1f - cropTop - cropBottom)).toInt().coerceIn(1, r.height - y)
        val cropped = Bitmap.createBitmap(r, x, y, w, h)
        dest.outputStream().use { cropped.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        return dest
    }

    fun humanBytes(bytes: Long): String = when {
        bytes < 0 -> "—"
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.0f KB".format(bytes / 1024.0)
        bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024))
        else -> "%.2f GB".format(bytes / (1024.0 * 1024 * 1024))
    }
}
