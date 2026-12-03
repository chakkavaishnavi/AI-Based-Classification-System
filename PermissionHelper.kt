package com.mini.gallerycleaner

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

object PermissionHelper {

    fun mediaPermission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasMediaPermission(c: Context): Boolean =
        ContextCompat.checkSelfPermission(c, mediaPermission()) == PackageManager.PERMISSION_GRANTED

    /** Android 8 and 9 need WRITE_EXTERNAL_STORAGE to delete photos. Newer versions use system dialogs. */
    fun needsWritePermission(): Boolean = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P

    fun hasWritePermission(c: Context): Boolean =
        !needsWritePermission() ||
            ContextCompat.checkSelfPermission(c, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    fun hasNotificationPermission(c: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun permissionsToRequest(): Array<String> {
        val list = mutableListOf(mediaPermission())
        if (needsWritePermission()) list.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        if (Build.VERSION.SDK_INT >= 33) list.add(Manifest.permission.POST_NOTIFICATIONS)
        return list.toTypedArray()
    }
}
