package com.mini.gallerycleaner

import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat

class SettingsActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        findViewById<View>(R.id.header).applyInsets(top = true)
        findViewById<View>(R.id.scroll).applyInsets(bottom = true)
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }

        val swLock = findViewById<SwitchCompat>(R.id.swLock)
        swLock.isChecked = Prefs.appLock(this)
        swLock.setOnCheckedChangeListener { _, checked -> Prefs.setAppLock(this, checked) }

        val swSecure = findViewById<SwitchCompat>(R.id.swSecure)
        swSecure.isChecked = Prefs.secureScreen(this)
        swSecure.setOnCheckedChangeListener { _, checked ->
            Prefs.setSecureScreen(this, checked)
            if (checked) {
                window.setFlags(
                    WindowManager.LayoutParams.FLAG_SECURE,
                    WindowManager.LayoutParams.FLAG_SECURE
                )
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }

        val swNotify = findViewById<SwitchCompat>(R.id.swNotify)
        swNotify.isChecked = Prefs.notifications(this)
        swNotify.setOnCheckedChangeListener { _, checked -> Prefs.setNotifications(this, checked) }

        val tvBlur = findViewById<TextView>(R.id.tvBlur)
        val seek = findViewById<SeekBar>(R.id.seekBlur)
        seek.progress = Prefs.blurThreshold(this) - 10
        tvBlur.text = "Blur threshold: ${seek.progress + 10}"
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                tvBlur.text = "Blur threshold: ${progress + 10}"
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}

            override fun onStopTrackingTouch(sb: SeekBar?) {
                Prefs.setBlurThreshold(this@SettingsActivity, (sb?.progress ?: 30) + 10)
            }
        })

        findViewById<Button>(R.id.btnClear).setOnClickListener {
            SecureStore.clear(this)
            Toast.makeText(this, "Saved scan data erased", Toast.LENGTH_SHORT).show()
        }
    }
}
