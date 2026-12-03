package com.mini.gallerycleaner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

class Analysis(
    val sharpness: Double,   // variance of the Laplacian (higher = sharper)
    val brightness: Double,  // mean gray level 0..255
    val contrast: Double,    // std-dev of gray level
    val hashH: Long,         // horizontal difference hash (64 bit)
    val hashV: Long          // vertical difference hash (64 bit)
)

object ImageAnalyzer {
    private const val TARGET = 256

    fun analyze(context: Context, uri: Uri): Analysis? {
        return try {
            val bmp = decode(context, uri) ?: return null
            try {
                compute(bmp)
            } finally {
                bmp.recycle()
            }
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    private fun decode(context: Context, uri: Uri): Bitmap? {
        val cr = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val longest = max(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (longest / (sample * 2) >= TARGET) sample *= 2

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null

        val scale = TARGET.toFloat() / max(raw.width, raw.height)
        if (scale >= 1f) return raw
        val w = max(1, (raw.width * scale).roundToInt())
        val h = max(1, (raw.height * scale).roundToInt())
        val scaled = Bitmap.createScaledBitmap(raw, w, h, true)
        if (scaled !== raw) raw.recycle()
        return scaled
    }

    private fun compute(bmp: Bitmap): Analysis? {
        val w = bmp.width
        val h = bmp.height
        if (w < 16 || h < 16) return null

        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val gray = DoubleArray(w * h)
        var sum = 0.0
        for (i in px.indices) {
            val p = px[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val v = 0.299 * r + 0.587 * g + 0.114 * b
            gray[i] = v
            sum += v
        }
        val n = gray.size
        val mean = sum / n

        var varSum = 0.0
        for (v in gray) {
            val d = v - mean
            varSum += d * d
        }
        val contrast = sqrt(varSum / n)

        // Variance of Laplacian = classic blur measure
        var lSum = 0.0
        var lSq = 0.0
        var cnt = 0
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val i = row + x
                val lap = 4 * gray[i] - gray[i - 1] - gray[i + 1] - gray[i - w] - gray[i + w]
                lSum += lap
                lSq += lap * lap
                cnt++
            }
        }
        val lMean = lSum / cnt
        val sharp = lSq / cnt - lMean * lMean

        return Analysis(sharp, mean, contrast, hashH(gray, w, h), hashV(gray, w, h))
    }

    private fun resize(gray: DoubleArray, w: Int, h: Int, tw: Int, th: Int): DoubleArray {
        val out = DoubleArray(tw * th)
        for (ty in 0 until th) {
            val y0 = ty * h / th
            val y1 = max(y0 + 1, (ty + 1) * h / th)
            for (tx in 0 until tw) {
                val x0 = tx * w / tw
                val x1 = max(x0 + 1, (tx + 1) * w / tw)
                var s = 0.0
                var c = 0
                for (y in y0 until y1) {
                    for (x in x0 until x1) {
                        s += gray[y * w + x]
                        c++
                    }
                }
                out[ty * tw + tx] = s / c
            }
        }
        return out
    }

    private fun hashH(gray: DoubleArray, w: Int, h: Int): Long {
        val g = resize(gray, w, h, 9, 8)
        var bits = 0L
        var idx = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                if (g[y * 9 + x] < g[y * 9 + x + 1]) bits = bits or (1L shl idx)
                idx++
            }
        }
        return bits
    }

    private fun hashV(gray: DoubleArray, w: Int, h: Int): Long {
        val g = resize(gray, w, h, 8, 9)
        var bits = 0L
        var idx = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                if (g[y * 8 + x] < g[(y + 1) * 8 + x]) bits = bits or (1L shl idx)
                idx++
            }
        }
        return bits
    }
}
