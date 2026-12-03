package com.mini.gallerycleaner

import android.os.SystemClock

/** Tracks whether the user recently passed the device-credential check. */
object LockState {
    private const val TIMEOUT_MS = 30_000L
    private var unlocked = false
    private var lastPause = 0L

    fun unlock() {
        unlocked = true
        lastPause = SystemClock.elapsedRealtime()
    }

    fun markPause() {
        lastPause = SystemClock.elapsedRealtime()
    }

    fun isUnlocked(): Boolean =
        unlocked && (SystemClock.elapsedRealtime() - lastPause) < TIMEOUT_MS
}
