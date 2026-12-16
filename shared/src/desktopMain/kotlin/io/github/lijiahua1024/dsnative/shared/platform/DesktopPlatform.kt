package io.github.lijiahua1024.dsnative.shared.platform

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.security.SecureRandom
import java.security.spec.AlgorithmParameterSpec
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private class DesktopKV(private val file: File) : KVStore {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val lock = Any()
    private val map: MutableMap<String, String> = load()

    private fun load(): MutableMap<String, String> = synchronized(lock) {
        if (!file.exists()) return mutableMapOf()
        runCatching {
            val el = json.parseToJsonElement(file.readText())
            el.jsonObject.mapValues { it.value.jsonPrimitive.contentOrNull ?: "" }.toMutableMap()
        }.getOrElse { mutableMapOf() }
    }

    private fun persist() = synchronized(lock) {
        file.parentFile?.mkdirs()
        val obj = buildJsonObject {
            map.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
        }
        file.writeText(json.encodeToString(JsonObject.serializer(), obj))
    }

    private fun read(key: String): String? = synchronized(lock) { map[key] }

    override fun getBoolean(key: String, default: Boolean): Boolean =
        read(key)?.toBooleanStrictOrNull() ?: default

    override fun getInt(key: String, default: Int): Int =
        read(key)?.toIntOrNull() ?: default

    override fun getLong(key: String, default: Long): Long =
        read(key)?.toLongOrNull() ?: default

    override fun getString(key: String, default: String?): String? =
        read(key) ?: default

    override fun putBoolean(key: String, value: Boolean) = synchronized(lock) {
        map[key] = value.toString(); persist()
    }

    override fun putInt(key: String, value: Int) = synchronized(lock) {
        map[key] = value.toString(); persist()
    }

    override fun putLong(key: String, value: Long) = synchronized(lock) {
        map[key] = value.toString(); persist()
    }

    override fun putString(key: String, value: String?) = synchronized(lock) {
        if (value == null) map.remove(key) else map[key] = value
        persist()
    }

    override fun remove(key: String) = synchronized(lock) {
        map.remove(key); persist()
    }

    override fun allKeys(): Set<String> = synchronized(lock) { map.keys.toSet() }
}

private class DesktopSecure(private val baseDir: File) : SecureStore {
    private val dataFile = File(baseDir, "secure.dat")
    private val keyFile = File(baseDir, ".sek")
    private val TRANSFORMATION = "AES/GCM/NoPadding"
    private val IV_LENGTH = 12

    private fun secretKey(): SecretKey {
        if (keyFile.exists()) {
            val encoded = keyFile.readBytes()
            return SecretKeySpec(encoded, "AES")
        }
        val kg = KeyGenerator.getInstance("AES")
        kg.init(256)
        val key = kg.generateKey()
        baseDir.mkdirs()
        keyFile.writeBytes(key.encoded)
        return key
    }

    override fun read(): String? {
        if (!dataFile.exists()) return null
        return try {
            val bytes = dataFile.readBytes()
            if (bytes.size <= IV_LENGTH) return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, bytes, 0, IV_LENGTH))
            String(cipher.doFinal(bytes, IV_LENGTH, bytes.size - IV_LENGTH), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    override fun write(value: String?): Boolean {
        if (value.isNullOrEmpty()) {
            dataFile.delete()
            return true
        }
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            val out = java.util.Arrays.copyOf(iv, iv.size + encrypted.size)
            System.arraycopy(encrypted, 0, out, iv.size, encrypted.size)
            baseDir.mkdirs()
            dataFile.writeBytes(out)
            true
        } catch (e: Exception) {
            false
        }
    }
}

private class DesktopFileFs : FsStore {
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
                out.write(content.toByteArray(Charsets.UTF_8))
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
    private val baseDir = File(System.getProperty("user.home"), ".dsnative")
    private val filesDir = File(baseDir, "files").apply { mkdirs() }
    private val cacheDir = File(baseDir, "cache").apply { mkdirs() }
    private val downloadDir = File(System.getProperty("user.home"), "Downloads")
    private var secure: SecureStore? = null

    actual val paths: PlatformPaths = PlatformPaths(
        filesDir = filesDir.absolutePath,
        cacheDir = cacheDir.absolutePath,
        downloadDir = downloadDir.absolutePath.takeIf { File(it).exists() },
    )

    actual val fsStore: FsStore = DesktopFileFs()

    actual fun attachContext(handle: Any?) {
        // desktop 无平台句柄；目录在对象初始化时就绪。
    }

    actual fun kvStore(id: String): KVStore =
        DesktopKV(File(filesDir, "kv/$id.json"))

    actual fun secureStore(): SecureStore =
        secure ?: DesktopSecure(baseDir).also { secure = it }

    actual fun openUrl(url: String) {
        runCatching {
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI(url))
        }
    }

    actual fun copyToClipboard(text: String) {
        runCatching {
            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
        }
    }

    actual fun toast(message: String) {
        // 桌面无全局系统 Toast；#617 接入 SnackbarHost 通知桥前先落到标准输出。
        println("[toast] $message")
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
