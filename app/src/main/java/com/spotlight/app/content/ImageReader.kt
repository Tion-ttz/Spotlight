package com.spotlight.app.content

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.max

internal data class DecodedPhoto(val bitmap: Bitmap, val takenAt: Long)

/** 只接受系统文件选择器授予的 content URI。不缓存原图，按目标尺寸降采样。 */
internal fun readImage(resolver: ContentResolver, uri: Uri, maxSide: Int): DecodedPhoto {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    return decodeImage(maxSide) { resolver.openInputStream(uri) ?: throw IOException() }
}

internal fun decodeImage(maxSide: Int, stream: () -> InputStream): DecodedPhoto {
    require(maxSide > 0)
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    stream().use { BitmapFactory.decodeStream(it, null, options) }
    val side = max(options.outWidth, options.outHeight)
    if (options.outWidth <= 0 || options.outHeight <= 0 || side > 65_535) throw IOException()
    options.inJustDecodeBounds = false
    options.inPreferredConfig = Bitmap.Config.ARGB_8888
    options.inSampleSize = 1
    while (side / options.inSampleSize > maxSide) options.inSampleSize *= 2
    val input = stream().use { BitmapFactory.decodeStream(it, null, options) } ?: throw IOException()
    val exif = try {
        stream().use { ExifInterface(it) }
    } catch (_: IOException) {
        null
    }
    val date = exif?.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
        ?: exif?.getAttribute(ExifInterface.TAG_DATETIME)
    val taken = date?.let {
        runCatching { SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ROOT).parse(it)?.time }.getOrNull()
    } ?: 0L
    val orientation = exif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) ?: 1
    val transform = Matrix().apply {
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(-90f); postScale(-1f, 1f) }
        }
    }
    val result = if (transform.isIdentity) input else {
        Bitmap.createBitmap(input, 0, 0, input.width, input.height, transform, true).also {
            if (it !== input) input.recycle()
        }
    }
    return DecodedPhoto(result, taken)
}
