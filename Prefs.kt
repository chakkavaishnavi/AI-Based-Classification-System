package com.mini.gallerycleaner

import android.content.Context

/** Non-sensitive settings only. Scan results are stored encrypted (see SecureStore). */
object Prefs {
    private fun sp(c: Context) =
        c.applicationContext.getSharedPreferences("pixsweep_prefs", Context.MODE_PRIVATE)

    fun blurThreshold(c: Context): Int = sp(c).getInt("blur_threshold", 40).coerceIn(10, 110)
    fun setBlurThreshold(c: Context, v: Int) = sp(c).edit().putInt("blur_threshold", v).apply()

    fun appLock(c: Context): Boolean = sp(c).getBoolean("app_lock", true)
    fun setAppLock(c: Context, v: Boolean) = sp(c).edit().putBoolean("app_lock", v).apply()

    fun secureScreen(c: Context): Boolean = sp(c).getBoolean("secure_screen", true)
    fun setSecureScreen(c: Context, v: Boolean) = sp(c).edit().putBoolean("secure_screen", v).apply()

    fun notifications(c: Context): Boolean = sp(c).getBoolean("notifications", true)
    fun setNotifications(c: Context, v: Boolean) = sp(c).edit().putBoolean("notifications", v).apply()
}
