package com.pgdevhouse.callerlens.messaging

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Bounded single-photo preparation for the MMS composer. Original file is never modified. */
internal suspend fun prepareMmsPhoto(context: Context, uri: Uri, budget: Int = 245_000): MmsPart = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val mime = resolver.getType(uri).orEmpty()
    require(budget in 8_000..245_000) { "Not enough space for another photo." }
    require(mime.startsWith("image/")) { "Choose a photo." }
    val original = if (mmsMediaAllowed(mime)) try { readMmsPart(context, uri) }
    catch (e: CancellationException) { throw e }
    catch (_: Exception) { null } else null
    // Leave small images, including animated GIFs, untouched.
    if (original != null && original.bytes.size <= budget) return@withContext original
    require(mime != "image/gif") { "Animated GIF is too large for MMS. Choose a smaller image." }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "This image format could not be decoded." }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
    val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: error("Could not open photo.")
    var bitmap = decoded
    try {
        val orientation = runCatching { resolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) } }.getOrNull()
        val transform = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(-90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
                else -> Unit
            }
        }
        if (!transform.isIdentity) {
            bitmap = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, transform, true)
            if (bitmap !== decoded) decoded.recycle()
        }
        repeat(6) {
            for (quality in listOf(85, 70, 55, 40)) {
                val buffer = ByteArrayOutputStream()
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, buffer)) { "Could not compress photo." }
                if (buffer.size() <= budget) return@withContext MmsPart("image/jpeg", "photo.jpg", buffer.toByteArray())
            }
            val scaled = Bitmap.createScaledBitmap(bitmap, (bitmap.width * .75).toInt().coerceAtLeast(1), (bitmap.height * .75).toInt().coerceAtLeast(1), true)
            if (scaled !== bitmap) bitmap.recycle()
            bitmap = scaled
        }
        error("Photo could not be compressed within the MMS limit.")
    } finally { bitmap.recycle() }
}
