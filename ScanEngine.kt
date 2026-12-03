package com.mini.gallerycleaner

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Categorises every photo into exactly one bucket (priority order):
 * Screenshot > Duplicate > Low quality (dark/bright/flat) > Blurry > Low quality (tiny).
 * Nothing is ever deleted here - this only produces suggestions.
 */
object ScanEngine {
    private const val DUP_MAX_DISTANCE = 10      // out of 128 hash bits
    private const val DARK_MEAN = 30.0
    private const val BRIGHT_MEAN = 235.0
    private const val FLAT_CONTRAST = 12.0
    private const val MIN_PIXELS = 300_000       // ~0.3 MP

    suspend fun scan(
        context: Context,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): ScanResult = withContext(Dispatchers.Default) {
        val app = context.applicationContext
        val blurThreshold = Prefs.blurThreshold(app)
        val photos = MediaRepository.loadPhotos(app)

        val screenshotIds = HashSet<Long>()
        val toAnalyze = ArrayList<Photo>()
        for (p in photos) {
            if (isScreenshot(p)) screenshotIds.add(p.id) else toAnalyze.add(p)
        }

        // ---- 1. analyse photos (in small parallel chunks) ----
        val analyses = HashMap<Long, Analysis>()
        val total = toAnalyze.size
        var done = 0
        onProgress(0, total)
        for (chunk in toAnalyze.chunked(24)) {
            val results = chunk.map { p -> async { p to ImageAnalyzer.analyze(app, p.uri) } }.awaitAll()
            for ((p, a) in results) if (a != null) analyses[p.id] = a
            done += chunk.size
            onProgress(done, total)
            ensureActive()
        }

        // ---- 2. duplicate groups (union-find over hash distance) ----
        val cand = toAnalyze.filter { (analyses[it.id]?.contrast ?: 0.0) >= 10.0 }
        val hH = LongArray(cand.size) { analyses.getValue(cand[it].id).hashH }
        val hV = LongArray(cand.size) { analyses.getValue(cand[it].id).hashV }
        val parent = IntArray(cand.size) { it }

        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) r = parent[r]
            var c = x
            while (parent[c] != r) {
                val next = parent[c]
                parent[c] = r
                c = next
            }
            return r
        }

        for (i in cand.indices) {
            for (j in i + 1 until cand.size) {
                val dh = java.lang.Long.bitCount(hH[i] xor hH[j])
                if (dh > DUP_MAX_DISTANCE) continue
                val d = dh + java.lang.Long.bitCount(hV[i] xor hV[j])
                if (d <= DUP_MAX_DISTANCE && aspectClose(cand[i], cand[j])) {
                    val a = find(i)
                    val b = find(j)
                    if (a != b) parent[a] = b
                }
            }
            if (i % 200 == 0) ensureActive()
        }

        val groups = HashMap<Int, MutableList<Int>>()
        for (i in cand.indices) groups.getOrPut(find(i)) { mutableListOf() }.add(i)

        val duplicateFlags = HashMap<Long, Flagged>()
        for (g in groups.values) {
            if (g.size < 2) continue
            val keeper = g.maxWithOrNull(
                compareBy<Int>({ analyses.getValue(cand[it].id).sharpness }, { cand[it].size })
            ) ?: continue
            for (idx in g) {
                if (idx == keeper) continue
                val p = cand[idx]
                duplicateFlags[p.id] = Flagged(
                    p.id, p.name, p.size, Category.DUPLICATES,
                    "Near-identical to ${cand[keeper].name}"
                )
            }
        }

        // ---- 3. assign one category per photo ----
        val flagged = ArrayList<Flagged>()
        for (p in photos) {
            if (p.id in screenshotIds) {
                flagged.add(Flagged(p.id, p.name, p.size, Category.SCREENSHOTS, "Screenshot"))
                continue
            }
            val dup = duplicateFlags[p.id]
            if (dup != null) {
                flagged.add(dup)
                continue
            }

            val a = analyses[p.id] ?: continue
            val reason: Pair<Category, String>? = when {
                a.brightness < DARK_MEAN -> Category.LOW_QUALITY to "Too dark"
                a.brightness > BRIGHT_MEAN -> Category.LOW_QUALITY to "Too bright"
                a.contrast < FLAT_CONTRAST -> Category.LOW_QUALITY to "Almost no detail"
                a.sharpness < blurThreshold ->
                    Category.BLURRY to "Blur score ${a.sharpness.roundToInt()} (limit $blurThreshold)"
                p.width > 0 && p.height > 0 && p.width.toLong() * p.height < MIN_PIXELS ->
                    Category.LOW_QUALITY to "Low resolution (${p.width}x${p.height})"
                else -> null
            }
            if (reason != null) {
                flagged.add(Flagged(p.id, p.name, p.size, reason.first, reason.second))
            }
        }

        ScanResult(System.currentTimeMillis(), photos.size, flagged)
    }

    private fun isScreenshot(p: Photo): Boolean {
        val path = p.relativePath.lowercase()
        val name = p.name.lowercase()
        return path.contains("screenshot") || path.contains("screen_shot") ||
            name.startsWith("screenshot") || name.startsWith("screen_shot")
    }

    private fun aspectClose(a: Photo, b: Photo): Boolean {
        if (a.width <= 0 || a.height <= 0 || b.width <= 0 || b.height <= 0) return true
        val ra = a.width.toDouble() / a.height
        val rb = b.width.toDouble() / b.height
        return abs(ra - rb) / max(ra, rb) < 0.05
    }
}
