package com.mini.gallerycleaner

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

class MainActivity : BaseActivity() {

    private lateinit var tvSummaryTitle: TextView
    private lateinit var tvSummarySub: TextView
    private lateinit var cardPermission: View
    private lateinit var cardProgress: View
    private lateinit var tvProgress: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var categoryContainer: android.widget.LinearLayout
    private lateinit var btnScan: Button

    private var scanning = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            refreshUi()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<View>(R.id.header).applyInsets(top = true)
        findViewById<View>(R.id.scroll).applyInsets(bottom = true)

        tvSummaryTitle = findViewById(R.id.tvSummaryTitle)
        tvSummarySub = findViewById(R.id.tvSummarySub)
        cardPermission = findViewById(R.id.cardPermission)
        cardProgress = findViewById(R.id.cardProgress)
        tvProgress = findViewById(R.id.tvProgress)
        progressBar = findViewById(R.id.progressBar)
        categoryContainer = findViewById(R.id.categoryContainer)
        btnScan = findViewById(R.id.btnScan)

        findViewById<Button>(R.id.btnGrant).setOnClickListener {
            permissionLauncher.launch(PermissionHelper.permissionsToRequest())
        }
        btnScan.setOnClickListener { startScan() }
        findViewById<View>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
    }

    private fun refreshUi() {
        val granted = PermissionHelper.hasMediaPermission(this)
        cardPermission.visibility = if (granted) View.GONE else View.VISIBLE
        btnScan.visibility = if (granted) View.VISIBLE else View.GONE
        btnScan.isEnabled = !scanning
        if (granted) ScanWorker.schedule(this)
        renderResult(ScanStore.load(this))
    }

    private fun renderResult(result: ScanResult?) {
        if (result == null) {
            tvSummaryTitle.text = "No scan yet"
            tvSummarySub.text = "Tap \"Scan gallery\" to find photos you can clean up."
        } else {
            val n = result.items.size
            tvSummaryTitle.text = if (n == 0) "Your gallery looks clean" else "$n photos to review"
            val whenText = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                .format(Date(result.timeMillis))
            tvSummarySub.text = "About ${Format.bytes(result.totalBytes())} can be freed" +
                " \u00b7 ${result.totalPhotos} photos scanned \u00b7 $whenText"
        }

        categoryContainer.removeAllViews()
        for (cat in Category.values()) {
            val count = result?.of(cat)?.size ?: 0
            val bytes = result?.bytesOf(cat) ?: 0L
            val card = layoutInflater.inflate(R.layout.view_category_card, categoryContainer, false)
            card.findViewById<View>(R.id.dot).backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, cat.colorRes))
            card.findViewById<TextView>(R.id.tvTitle).text = cat.title
            card.findViewById<TextView>(R.id.tvDesc).text = cat.description
            card.findViewById<TextView>(R.id.tvCount).text = count.toString()
            card.findViewById<TextView>(R.id.tvSize).text = Format.bytes(bytes)
            card.setOnClickListener {
                if (count == 0) {
                    Toast.makeText(this, "Nothing to review in ${cat.title}", Toast.LENGTH_SHORT).show()
                } else {
                    startActivity(
                        Intent(this, CategoryActivity::class.java)
                            .putExtra(CategoryActivity.EXTRA_CATEGORY, cat.key)
                    )
                }
            }
            categoryContainer.addView(card)
        }
    }

    private fun startScan() {
        if (scanning) return
        if (!PermissionHelper.hasMediaPermission(this)) {
            Toast.makeText(this, "Gallery permission is required", Toast.LENGTH_SHORT).show()
            return
        }
        scanning = true
        btnScan.isEnabled = false
        cardProgress.visibility = View.VISIBLE
        progressBar.isIndeterminate = true
        tvProgress.text = "Reading gallery\u2026"

        lifecycleScope.launch {
            try {
                val app = applicationContext
                val result = ScanEngine.scan(app) { done, total ->
                    runOnUiThread {
                        progressBar.isIndeterminate = false
                        progressBar.max = total
                        progressBar.progress = done
                        tvProgress.text = "Analysing $done / $total"
                    }
                }
                withContext(Dispatchers.IO) { ScanStore.save(app, result) }
                renderResult(result)
                Notifier.notifyResults(app, result.items.size, result.totalBytes())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Scan failed: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                scanning = false
                cardProgress.visibility = View.GONE
                btnScan.isEnabled = true
            }
        }
    }
}
