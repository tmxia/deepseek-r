package io.github.lijiahua1024.dsnative.shared.platform

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.widget.Toast
import com.tencent.mmkv.MMKV
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private class AndroidKV(private val mmkv: MMKV) : KVStore {
    override fun getBoolean(key: String, default: Boolean) = mmkv.getBoolean(key, default)
    override fun getInt(key: String, default: Int) = mmkv.getInt(key, default)
    override fun getLong(key: String, default: Long) = mmkv.getLong(key, default)
    override fun getString(key: String, default: String?) = mmkv.getString(key, default)

    override fun putBoolean(key: String, value: Boolean) { mmkv.encode(key, value) }
    override fun putInt(key: String, value: Int) { mmkv.encode(key, value) }
    override fun putLong(key: String, value: Long) { mmkv.encode(key, value) }
    override fun putString(key: String, value: String?) {
        if (value == null) mmkv.removeValueForKey(key) else mmkv.encode(key, value)
    }

    override fun remove(key: String) = mmkv.removeValueForKey(key)
    override fun allKeys(): Set<String> = mmkv.allKeys()?.toSet() ?: emptySet()
}

private class AndroidSecure : SecureStore {
    private val VALUE = "encrypted"
    private val TRANSFORMATION = "AES/GCM/NoPadding"
    private val IV_LENGTH = 12
    private val KEY_ALIAS = "deepseek-api-key"

    override fun read(): String? {
        val stored = kv().decodeString(VALUE, null) ?: return null
        return try {
            val bytes = Base64.decode(stored, Base64.NO_WRAP)
            if (bytes.size <= IV_LENGTH) return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_LENGTH))
            String(cipher.doFinal(bytes, IV_LENGTH, bytes.size - IV_LENGTH), StandardCharsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    override fun write(value: String?): Boolean {
        if (value.isNullOrEmpty()) {
            kv().removeValueForKey(VALUE)
            return true
        }
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8))
            val bytes = java.util.Arrays.copyOf(iv, iv.size + encrypted.size)
            System.arraycopy(encrypted, 0, bytes, iv.size, encrypted.size)
            kv().encode(VALUE, Base64.encodeToString(bytes, Base64.NO_WRAP))
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun kv(): MMKV = MMKV.mmkvWithID("credentials")!!

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return generator.generateKey()
    }
}

private class AndroidFileFs : FsStore {
    override fun join(parent: String, name: String): String = File(parent, name).absolutePath
    override fun mkdirs(path: String) { File(path).mkdirs() }
    override fun exists(path: String): Boolean = File(path).exists()
    override fun isFile(path: String): Boolean = File(path).isFile
    override fun length(path: String): Long = File(path).length()
    override fun listChildren(dir: String): List<String> =
        File(dir).listFiles()?.map { it.absolutePath } ?: emptyList()
    override fun canonicalParent(path: String): String? =
        File(path).canonicalFile.parentFile?.absolutePath
    override fun readBytes(path: String): ByteArray? =
        runCatching { File(path).readBytes() }.getOrNull()
    override fun writeBytes(path: String, bytes: ByteArray) {
        val f = File(path)
        f.parentFile?.mkdirs()
        f.writeBytes(bytes)
    }
    override fun atomicWriteText(path: String, content: String) {
        val target = File(path)
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp.${System.nanoTime()}")
        try {
            FileOutputStream(tmp).use { out ->
                out.write(content.toByteArray(StandardCharsets.UTF_8))
                out.flush()
                runCatching { out.fd.sync() }
            }
            if (!tmp.renameTo(target)) {
                if (target.exists() && target.delete() && tmp.renameTo(target)) return
                throw java.io.IOException("Failed to move ${tmp.name} to ${target.name}")
            }
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
    }
    override fun delete(path: String): Boolean = File(path).delete()
    override fun newTempFile(prefix: String, suffix: String, dir: String): String =
        File.createTempFile(prefix, suffix, File(dir)).absolutePath
}

actual object Platform {
    private var ctx: Context? = null
    private var secure: SecureStore? = null

    actual val paths: PlatformPaths
        get() {
            val c = ctx ?: error("Platform.attachContext not initialized")
            val download = c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.absolutePath
            return PlatformPaths(c.filesDir.absolutePath, c.cacheDir.absolutePath, download)
        }

    actual val fsStore: FsStore = AndroidFileFs()

    actual fun attachContext(handle: Any?) {
        ctx = handle as Context?
        if (ctx != null) MMKV.initialize(ctx)
    }

    actual fun kvStore(id: String): KVStore = AndroidKV(MMKV.mmkvWithID(id)!!)

    actual fun secureStore(): SecureStore = secure ?: AndroidSecure().also { secure = it }

    actual fun openUrl(url: String) {
        val c = ctx ?: return
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            c.startActivity(intent)
        }
    }

    actual fun copyToClipboard(text: String) {
        val c = ctx ?: return
        val cm = c.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("text", text))
    }

    actual fun toast(message: String) {
        val c = ctx ?: return
        Toast.makeText(c, message, Toast.LENGTH_SHORT).show()
    }

    actual fun currentTimeMillis(): Long = System.currentTimeMillis()

    actual fun newUuid(): String = java.util.UUID.randomUUID().toString()

    actual fun formatStamp(millis: Long): String =
        java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS", java.util.Locale.US)
            .format(java.util.Date(millis))

    actual fun currentHour(): Int =
        java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)

    actual fun systemLanguageIsZh(): Boolean =
        java.util.Locale.getDefault().language == "zh"

    actual fun startOfDay(millis: Long): Long {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    actual fun monthLabel(millis: Long): String =
        java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.getDefault())
            .format(java.util.Date(millis))

    actual fun normalizeNfc(text: String): String =
        java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFC)
}
