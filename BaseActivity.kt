package com.mini.gallerycleaner

import android.app.Activity
import android.app.KeyguardManager
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

/**
 * Security wrapper for every screen:
 *  - FLAG_SECURE (blocks screenshots / hides content in the recent-apps preview)
 *  - screen-lock (PIN / pattern / fingerprint) required on open and after 30 s in background
 */
abstract class BaseActivity : AppCompatActivity() {

    private var authPending = false

    private val authLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            authPending = false
            if (result.resultCode == Activity.RESULT_OK) {
                LockState.unlock()
                setContentVisible(true)
            } else {
                finishAffinity()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Prefs.secureScreen(this)) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        }
    }

    override fun onResume() {
        super.onResume()
        enforceLock()
    }

    override fun onPause() {
        super.onPause()
        LockState.markPause()
    }

    private fun enforceLock() {
        if (!Prefs.appLock(this) || authPending) return
        if (LockState.isUnlocked()) {
            setContentVisible(true)
            return
        }
        val km = getSystemService(KeyguardManager::class.java)
        val intent = km?.createConfirmDeviceCredentialIntent(
            getString(R.string.lock_title),
            getString(R.string.lock_message)
        )
        if (intent == null) {
            // Device has no screen lock configured - nothing to verify against.
            LockState.unlock()
            setContentVisible(true)
            return
        }
        authPending = true
        setContentVisible(false)
        authLauncher.launch(intent)
    }

    private fun setContentVisible(visible: Boolean) {
        findViewById<View>(android.R.id.content)?.visibility =
            if (visible) View.VISIBLE else View.INVISIBLE
    }
}
