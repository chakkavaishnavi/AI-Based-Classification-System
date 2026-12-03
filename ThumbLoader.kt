package com.mini.gallerycleaner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.LruCache
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

object ThumbLoader {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    suspend fun load(context: Context, id: Long, px: Int = 320): Bitmap? = withContext(Dispatchers.IO) {
        val key = "$id-$px"
        val cached = cache.get(key)
        if (cached != null) return@withContext cached
        try {
            val app = context.applicationContext
            val bmp: Bitmap? =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    app.contentResolver.loadThumbnail(imageUri(id), Size(px, px), null)
                } else {
                    decodeSampled(app, id, px)
                }
            if (bmp != null) cache.put(key, bmp)
            bmp
        } catch (e: Exception) {
            null
        }
    }

    /** Fallback for Android 8 and 9: decode a reduced-size copy of the photo. */
    private fun decodeSampled(context: Context, id: Long, px: Int): Bitmap? {
        val uri = imageUri(id)
        val cr = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= px) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }
}
