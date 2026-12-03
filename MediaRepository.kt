package com.mini.gallerycleaner

import android.content.Context
import android.os.Build
import android.provider.MediaStore

object MediaRepository {

    @Suppress("DEPRECATION")
    fun loadPhotos(context: Context): List<Photo> {
        val list = ArrayList<Photo>()
        // RELATIVE_PATH exists only on Android 10+; older versions use the full file path (DATA).
        val pathColumn =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.Images.Media.RELATIVE_PATH
            else MediaStore.Images.Media.DATA
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            pathColumn
        )
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC"
        )?.use { c ->
            val idI = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameI = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val sizeI = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
            val wI = c.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
            val hI = c.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
            val pathI = c.getColumnIndexOrThrow(pathColumn)
            while (c.moveToNext()) {
                list.add(
                    Photo(
                        id = c.getLong(idI),
                        name = c.getString(nameI) ?: "image",
                        size = c.getLong(sizeI),
                        width = c.getInt(wI),
                        height = c.getInt(hI),
                        relativePath = c.getString(pathI) ?: ""
                    )
                )
            }
        }
        return list
    }
}
