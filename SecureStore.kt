package com.mini.gallerycleaner

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Scan results are encrypted with AES-256-GCM. The key lives in the Android Keystore
 * (hardware-backed where available) and never leaves it.
 */
object SecureStore {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "pixsweep_scan_cache_key"
    private const val FILE_NAME = "scan_cache.enc"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private fun file(context: Context) = File(context.applicationContext.filesDir, FILE_NAME)

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        val existing = ks.getKey(ALIAS, null)
        if (existing is SecretKey) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    @Synchronized
    fun write(context: Context, text: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val enc = cipher.doFinal(text.toByteArray(Charsets.UTF_8))
        val out = ByteArray(1 + iv.size + enc.size)
        out[0] = iv.size.toByte()
        System.arraycopy(iv, 0, out, 1, iv.size)
        System.arraycopy(enc, 0, out, 1 + iv.size, enc.size)
        file(context).writeBytes(out)
    }

    @Synchronized
    fun read(context: Context): String? {
        val f = file(context)
        if (!f.exists()) return null
        return try {
            val data = f.readBytes()
            val ivLen = data[0].toInt()
            val iv = data.copyOfRange(1, 1 + ivLen)
            val enc = data.copyOfRange(1 + ivLen, data.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(enc), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    @Synchronized
    fun clear(context: Context) {
        val f = file(context)
        if (f.exists()) f.delete()
    }
}

object ScanStore {
    fun save(context: Context, result: ScanResult) {
        val arr = JSONArray()
        for (f in result.items) {
            arr.put(
                JSONObject()
                    .put("id", f.id)
                    .put("name", f.name)
                    .put("size", f.size)
                    .put("cat", f.category.key)
                    .put("reason", f.reason)
            )
        }
        val root = JSONObject()
            .put("time", result.timeMillis)
            .put("total", result.totalPhotos)
            .put("items", arr)
        SecureStore.write(context, root.toString())
    }

    fun load(context: Context): ScanResult? {
        val text = SecureStore.read(context) ?: return null
        return try {
            val root = JSONObject(text)
            val arr = root.getJSONArray("items")
            val items = ArrayList<Flagged>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val cat = Category.fromKey(o.getString("cat")) ?: continue
                items.add(
                    Flagged(o.getLong("id"), o.getString("name"), o.getLong("size"), cat, o.getString("reason"))
                )
            }
            ScanResult(root.getLong("time"), root.getInt("total"), items)
        } catch (e: Exception) {
            null
        }
    }

    fun remove(context: Context, ids: Set<Long>) {
        val current = load(context) ?: return
        save(context, current.copy(items = current.items.filter { it.id !in ids }))
    }
}
