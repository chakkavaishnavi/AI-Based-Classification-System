package com.mini.gallerycleaner

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.ContentResolver
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch

/**
 * Review screen + deletion. Deletion works on every supported Android version:
 *  - Android 11+ (API 30+): MediaStore.createDeleteRequest (one system dialog per batch of 100)
 *  - Android 10 (API 29):   delete each photo; Android asks the user per photo (RecoverableSecurityException)
 *  - Android 8-9 (API 26-28): delete directly after WRITE_EXTERNAL_STORAGE is granted
 *
 * After every step the app asks MediaStore which photos are really gone (including photos that
 * were only moved to the trash). A photo is removed from the app's list ONLY when MediaStore
 * confirms that it no longer exists on the phone, so the app and the real gallery always agree.
 * Photos that were only moved to the trash are removed for good with a second system request.
 * Progress is written to Logcat under the tag "PixSweepDelete".
 */
class CategoryActivity : BaseActivity() {

    companion object {
        const val EXTRA_CATEGORY = "category"
        private const val BATCH_SIZE = 100
        private const val TAG = "PixSweepDelete"
        private const val S_CURRENT = "cur"
        private const val S_QUEUE = "queue"
        private const val S_DELETED = "deleted"
        private const val S_BYTES = "bytes"
        private const val S_FAILED = "failed"
        private const val S_PURGING = "purging"
    }

    private lateinit var category: Category
    private lateinit var adapter: PhotoAdapter
    private lateinit var tvTitle: TextView
    private lateinit var tvEmpty: TextView
    private lateinit var btnDelete: Button
    private lateinit var btnSelectAll: TextView

    private var items: List<Flagged> = emptyList()
    private val batches = ArrayDeque<List<Flagged>>()
    private var currentBatch: List<Flagged> = emptyList()
    private val deletedIds = HashSet<Long>()
    private var deletedBytes = 0L
    private var failedCount = 0

    // true while the second request (permanent removal of photos left in the trash) is open
    private var purging = false

    // Plain-text report shown after deletion so problems can be diagnosed on any phone
    private val report = StringBuilder()

    // Android 8-10 one-by-one deletion
    private val legacyQueue = ArrayDeque<Flagged>()
    private var legacyCurrent: Flagged? = null

    // ---------- Android 11+ : batch delete request ----------
    private val deleteLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            val ok = result.resultCode == Activity.RESULT_OK
            Log.d(TAG, "System delete dialog finished, resultCode=${result.resultCode}")
            report.append("Android dialog result: ").append(if (ok) "ALLOWED" else "CANCELLED/REFUSED (code ${result.resultCode})").append("\n")
            if (purging) {
                purging = false
                countBatchResult(allowPurge = false)
                if (ok) deleteNextBatch() else finishDeletion()
            } else {
                val toPurge = countBatchResult(allowPurge = true)
                when {
                    !ok -> {
                        failedCount += toPurge.size
                        finishDeletion()
                    }
                    toPurge.isNotEmpty() -> {
                        // These photos were only moved to the trash. Ask Android to remove them for good.
                        purging = true
                        launchDeleteRequest(toPurge)
                    }
                    else -> deleteNextBatch()
                }
            }
        }

    // ---------- Android 10 : user permission for one photo ----------
    private val recoverLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            val f = legacyCurrent
            legacyCurrent = null
            if (result.resultCode == Activity.RESULT_OK && f != null) {
                try {
                    contentResolver.delete(f.uri, null, null)
                } catch (e: Exception) {
                    Log.w(TAG, "Delete after permission failed for ${f.id}", e)
                }
                processLegacyQueue()
            } else {
                countBatchResult(allowPurge = false)
                finishDeletion()
            }
        }

    // ---------- Android 8-9 : storage write permission ----------
    private val writePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                confirmDelete()
            } else {
                Toast.makeText(this, "Storage permission is required to delete photos", Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cat = Category.fromKey(intent.getStringExtra(EXTRA_CATEGORY))
        if (cat == null) {
            finish()
            return
        }
        category = cat
        setContentView(R.layout.activity_category)

        findViewById<View>(R.id.header).applyInsets(top = true)
        findViewById<View>(R.id.bottomBar).applyInsets(bottom = true)

        tvTitle = findViewById(R.id.tvTitle)
        tvEmpty = findViewById(R.id.tvEmpty)
        btnDelete = findViewById(R.id.btnDelete)
        btnSelectAll = findViewById(R.id.btnSelectAll)
        findViewById<TextView>(R.id.tvDescription).text = category.description + "  Tap to select, long-press to preview."

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        btnSelectAll.setOnClickListener { adapter.toggleSelectAll() }
        btnDelete.setOnClickListener { confirmDelete() }

        adapter = PhotoAdapter(
            scope = lifecycleScope,
            onSelectionChanged = { updateUi() },
            onPreview = { showPreview(it) }
        )
        val recycler = findViewById<RecyclerView>(R.id.recycler)
        recycler.layoutManager = GridLayoutManager(this, 3)
        recycler.adapter = adapter

        loadItems()
        restoreDeletionState(savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // Keep an unfinished deletion alive if the screen is recreated while a system dialog is open.
        outState.putLongArray(S_CURRENT, currentBatch.map { it.id }.toLongArray())
        outState.putLongArray(S_QUEUE, batches.flatten().map { it.id }.toLongArray())
        outState.putLongArray(S_DELETED, deletedIds.toLongArray())
        outState.putLong(S_BYTES, deletedBytes)
        outState.putInt(S_FAILED, failedCount)
        outState.putBoolean(S_PURGING, purging)
    }

    private fun restoreDeletionState(state: Bundle?) {
        if (state == null) return
        val byId = items.associateBy { it.id }
        currentBatch = (state.getLongArray(S_CURRENT) ?: LongArray(0)).mapNotNull { byId[it] }
        batches.clear()
        (state.getLongArray(S_QUEUE) ?: LongArray(0)).mapNotNull { byId[it] }
            .chunked(BATCH_SIZE)
            .forEach { batches.addLast(it) }
        deletedIds.clear()
        (state.getLongArray(S_DELETED) ?: LongArray(0)).forEach { deletedIds.add(it) }
        deletedBytes = state.getLong(S_BYTES)
        failedCount = state.getInt(S_FAILED)
        purging = state.getBoolean(S_PURGING)
    }

    private fun loadItems() {
        items = ScanStore.load(this)?.of(category) ?: emptyList()
        adapter.submit(items)
        updateUi()
    }

    private fun updateUi() {
        tvTitle.text = "${category.title} (${items.size})"
        tvEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        btnSelectAll.text = if (adapter.allSelected()) "Clear" else "Select all"
        val n = adapter.selected.size
        btnDelete.isEnabled = n > 0
        btnDelete.text = if (n > 0) "Delete selected ($n)" else "Select photos to delete"
    }

    private fun confirmDelete() {
        val sel = adapter.selectedItems()
        if (sel.isEmpty()) return

        // Android 8-9 cannot delete without the storage write permission.
        if (!PermissionHelper.hasWritePermission(this)) {
            writePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }

        val bytes = sel.sumOf { it.size }
        val extra =
            if (hasAllFilesAccess()) ""
            else if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) " Android 10 asks you to allow each photo."
            else " Android will ask you to confirm once more."
        AlertDialog.Builder(this)
            .setTitle("Delete ${sel.size} photos?")
            .setMessage(
                "About ${Format.bytes(bytes)} will be freed. These photos will be permanently " +
                    "deleted from your gallery.$extra"
            )
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue") { _, _ ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !hasAllFilesAccess()) askAllFilesAccess(sel)
                else startDeletion(sel)
            }
            .show()
    }

    private fun hasAllFilesAccess(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()

    /** Offer "All files access", which lets the app delete the photo files directly from the phone. */
    private fun askAllFilesAccess(sel: List<Flagged>) {
        AlertDialog.Builder(this)
            .setTitle("Delete directly from your phone?")
            .setMessage(
                "Allow \"All files access\" so PixSweep can remove the photos from your phone gallery " +
                    "itself. Turn the switch on, come back and press Delete again.\n\n" +
                    "Or continue with Android's own confirmation dialog."
            )
            .setPositiveButton("Allow access") { _, _ ->
                try {
                    startActivity(
                        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
                    )
                } catch (e: Exception) {
                    startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
            }
            .setNegativeButton("Use Android dialog") { _, _ -> startDeletion(sel, allowDirect = false) }
            .show()
    }

    @Suppress("DEPRECATION")
    private fun filePathOf(id: Long): String? =
        contentResolver.query(imageUri(id), arrayOf(MediaStore.Images.Media.DATA), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }

    /** Deletes the real photo files, removes their MediaStore rows, refreshes the gallery, then verifies. */
    private fun deleteDirect(sel: List<Flagged>) {
        lifecycleScope.launch {
            val state = withContext(Dispatchers.IO) {
                val paths = ArrayList<String>()
                for (f in sel) {
                    try {
                        val path = filePathOf(f.id)
                        if (path != null) {
                            val file = File(path)
                            if (file.exists()) file.delete()
                            paths.add(path)
                        }
                        contentResolver.delete(f.uri, null, null)
                    } catch (e: Exception) {
                        Log.w(TAG, "Direct delete failed for ${f.id}", e)
                    }
                }
                if (paths.isNotEmpty()) MediaScannerConnection.scanFile(applicationContext, paths.toTypedArray(), null, null)
                queryState(sel.map { it.id })
            }
            for (f in sel) {
                if (state != null && f.id !in state) {
                    deletedIds.add(f.id)
                    deletedBytes += f.size
                } else {
                    failedCount++
                }
            }
            report.append("Direct delete (All files access): checked ${sel.size} photos, ")
                .append(if (state == null) "check failed" else "${state.size} still exist")
                .append("\n")
            finishDeletion()
        }
    }

    private fun startDeletion(sel: List<Flagged>, allowDirect: Boolean = true) {
        if (allowDirect && hasAllFilesAccess()) {
            deletedIds.clear()
            deletedBytes = 0L
            failedCount = 0
            deleteDirect(sel)
            return
        }
        batches.clear()
        legacyQueue.clear()
        sel.chunked(BATCH_SIZE).forEach { batches.addLast(it) }
        deletedIds.clear()
        deletedBytes = 0L
        failedCount = 0
        purging = false
        deleteNextBatch()
    }

    private fun deleteNextBatch() {
        val batch = batches.removeFirstOrNull()
        if (batch == null) {
            finishDeletion()
            return
        }
        currentBatch = batch
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            launchDeleteRequest(batch)
        } else {
            legacyQueue.clear()
            legacyQueue.addAll(batch)
            processLegacyQueue()
        }
    }

    /** Android 11+: ask the system to delete [batch]; Android shows its own confirmation dialog. */
    private fun launchDeleteRequest(batch: List<Flagged>) {
        currentBatch = batch
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            countBatchResult(allowPurge = false)
            finishDeletion()
            return
        }
        try {
            val pi = MediaStore.createDeleteRequest(contentResolver, batch.map { it.uri })
            deleteLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
        } catch (e: Exception) {
            Log.e(TAG, "createDeleteRequest failed", e)
            Toast.makeText(this, "Could not start deletion: ${e.message}", Toast.LENGTH_LONG).show()
            purging = false
            countBatchResult(allowPurge = false)
            finishDeletion()
        }
    }

    /** Android 8, 9 and 10: delete the photos of the current batch one by one. */
    private fun processLegacyQueue() {
        while (true) {
            val f = legacyQueue.removeFirstOrNull()
            if (f == null) {
                countBatchResult(allowPurge = false)
                deleteNextBatch()
                return
            }
            try {
                contentResolver.delete(f.uri, null, null)
            } catch (e: SecurityException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && e is RecoverableSecurityException) {
                    // Android 10: ask the user for permission to delete this one photo.
                    legacyCurrent = f
                    recoverLauncher.launch(
                        IntentSenderRequest.Builder(e.userAction.actionIntent.intentSender).build()
                    )
                    return
                }
                Log.w(TAG, "Not allowed to delete ${f.id}", e)
            } catch (e: Exception) {
                Log.w(TAG, "Delete failed for ${f.id}", e)
            }
        }
    }

    /**
     * Ask MediaStore which photos of the current batch are really gone, and count them.
     * A photo only counts as deleted when MediaStore no longer lists it (trash included).
     * If the check itself fails, nothing is counted as deleted.
     * When [allowPurge] is true, photos that are only in the trash are returned (not counted yet)
     * so that the caller can ask Android to remove them permanently.
     */
    private fun countBatchResult(allowPurge: Boolean): List<Flagged> {
        val state = queryState(currentBatch.map { it.id })
        val toPurge = ArrayList<Flagged>()
        for (f in currentBatch) {
            when {
                state == null -> failedCount++
                f.id !in state -> {
                    deletedIds.add(f.id)
                    deletedBytes += f.size
                }
                state[f.id] == true && allowPurge -> toPurge.add(f)
                else -> failedCount++
            }
        }
        Log.d(
            TAG,
            "batch=${currentBatch.size} deletedSoFar=${deletedIds.size} failed=$failedCount purge=${toPurge.size}"
        )
        report.append("Checked ${currentBatch.size} photos in MediaStore: ")
            .append(if (state == null) "check failed" else "${state.size} still exist (${state.count { it.value }} in trash)")
            .append("\n")
        currentBatch = emptyList()
        return toPurge
    }

    private fun finishDeletion() {
        batches.clear()
        legacyQueue.clear()
        purging = false
        val count = deletedIds.size
        val bytes = deletedBytes
        val failed = failedCount
        if (count > 0) {
            ScanStore.remove(this, deletedIds.toSet())
            // Tell gallery apps that the media database changed so that they refresh.
            contentResolver.notifyChange(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, null)
        }
        val msg = when {
            count > 0 && failed == 0 -> "Deleted $count photos from your phone \u00b7 freed ${Format.bytes(bytes)}"
            count > 0 -> "Deleted $count photos from your phone; $failed could not be deleted"
            failed > 0 -> "$failed photos were not deleted (confirmation cancelled or Android refused). They stay in the list."
            else -> "No photos were deleted"
        }
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        val details = "$msg\n\n$report\nPhone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        report.setLength(0)
        if (count + failed > 0) {
            AlertDialog.Builder(this)
                .setTitle("Deletion report")
                .setMessage(details)
                .setPositiveButton("OK", null)
                .show()
        }
        deletedIds.clear()
        deletedBytes = 0L
        failedCount = 0
        loadItems()
    }

    /**
     * For every id of [ids] that still exists in the MediaStore, returns whether it is in the trash
     * (true) or still a normal photo (false). Ids missing from the map are really deleted.
     * Returns null when the MediaStore could not be queried, so success is never assumed.
     */
    private fun queryState(ids: List<Long>): Map<Long, Boolean>? {
        if (ids.isEmpty()) return emptyMap()
        val found = HashMap<Long, Boolean>()
        try {
            val withTrash = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
            val args = Bundle()
            args.putString(
                ContentResolver.QUERY_ARG_SQL_SELECTION,
                "${MediaStore.Images.Media._ID} IN (${ids.joinToString(",")})"
            )
            if (withTrash) {
                args.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
            }
            val projection =
                if (withTrash) arrayOf(MediaStore.Images.Media._ID, MediaStore.MediaColumns.IS_TRASHED)
                else arrayOf(MediaStore.Images.Media._ID)
            val cursor = contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, args, null
            ) ?: return null
            cursor.use { c ->
                val idx = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val trashIdx = if (withTrash) c.getColumnIndexOrThrow(MediaStore.MediaColumns.IS_TRASHED) else -1
                while (c.moveToNext()) {
                    found[c.getLong(idx)] = trashIdx >= 0 && c.getInt(trashIdx) == 1
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Could not verify deletion in MediaStore", e)
            return null
        }
        return found
    }

    private fun showPreview(item: Flagged) {
        val iv = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(24, 24, 24, 0)
        }
        lifecycleScope.launch {
            ThumbLoader.load(this@CategoryActivity, item.id, 1024)?.let { iv.setImageBitmap(it) }
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(item.name)
            .setMessage("${item.reason} \u00b7 ${Format.bytes(item.size)}")
            .setView(iv)
            .setPositiveButton("Close", null)
            .create()
        if (Prefs.secureScreen(this)) {
            dialog.window?.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        }
        dialog.show()
    }
}
