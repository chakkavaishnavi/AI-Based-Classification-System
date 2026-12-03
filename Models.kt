package com.mini.gallerycleaner

import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore

enum class Category(val key: String, val title: String, val description: String, val colorRes: Int) {
    DUPLICATES("duplicates", "Duplicates", "Near-identical photos. The sharpest copy is kept.", R.color.red),
    BLURRY("blurry", "Blurry", "Out-of-focus or shaky photos.", R.color.amber),
    SCREENSHOTS("screenshots", "Screenshots", "Screen captures you may no longer need.", R.color.blue),
    LOW_QUALITY("lowquality", "Low quality", "Too dark, too bright, flat or very small photos.", R.color.teal);

    companion object {
        fun fromKey(key: String?): Category? = values().firstOrNull { it.key == key }
    }
}

fun imageUri(id: Long): Uri =
    ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)

data class Photo(
    val id: Long,
    val name: String,
    val size: Long,
    val width: Int,
    val height: Int,
    val relativePath: String
) {
    val uri: Uri get() = imageUri(id)
}

data class Flagged(
    val id: Long,
    val name: String,
    val size: Long,
    val category: Category,
    val reason: String
) {
    val uri: Uri get() = imageUri(id)
}

data class ScanResult(
    val timeMillis: Long,
    val totalPhotos: Int,
    val items: List<Flagged>
) {
    fun of(category: Category): List<Flagged> = items.filter { it.category == category }
    fun totalBytes(): Long = items.sumOf { it.size }
    fun bytesOf(category: Category): Long = of(category).sumOf { it.size }
}
