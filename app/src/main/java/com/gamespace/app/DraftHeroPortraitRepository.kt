package com.gamespace.app

import android.content.Context
import android.graphics.BitmapFactory
import android.widget.ImageView
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

/** Loads hero head portraits from Moonton's public GMS hero catalog and caches them locally. */
object DraftHeroPortraitRepository {
    private const val CATALOG_URL = "https://api.gms.moontontech.com/api/gms/source/2669606/2756564"
    private const val MAX_PORTRAIT_BYTES = 900L * 1024L
    private val executor = Executors.newFixedThreadPool(2)
    private val lock = Any()
    @Volatile private var portraitUrls: Map<String, String>? = null

    fun load(context: Context, heroName: String, target: ImageView) {
        target.tag = heroName
        target.contentDescription = "$heroName hero portrait"
        executor.execute {
            try {
                val urls = portraitUrls ?: fetchCatalog(context.applicationContext).also { portraitUrls = it }
                val url = urls[key(heroName)] ?: return@execute
                val dir = File(context.cacheDir, "draft-hero-profiles").apply { mkdirs() }
                val file = File(dir, key(heroName).replace(' ', '-') + ".img")
                if (!file.isFile || file.length() !in 128L..MAX_PORTRAIT_BYTES) {
                    file.delete()
                    download(url, file)
                }
                val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: run { file.delete(); return@execute }
                target.post {
                    if (target.tag == heroName) target.setImageBitmap(bitmap)
                    else bitmap.recycle()
                }
            } catch (_: Throwable) {
                // Portrait is decorative; detection and profile data remain available offline.
            }
        }
    }

    private fun fetchCatalog(context: Context): Map<String, String> = synchronized(lock) {
        val cache = File(context.cacheDir, "draft-hero-catalog.json")
        val raw = if (cache.isFile && System.currentTimeMillis() - cache.lastModified() < 7L * 24 * 60 * 60 * 1000) {
            cache.readText(Charsets.UTF_8)
        } else {
            val connection = (URL(CATALOG_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12_000
                readTimeout = 18_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "GameSuite-DraftHelper/1.0")
            }
            try {
                connection.outputStream.use { it.write("{\"pageSize\":200}".toByteArray(Charsets.UTF_8)) }
                if (connection.responseCode !in 200..299) error("Hero catalog HTTP ${connection.responseCode}")
                connection.inputStream.bufferedReader().use { reader ->
                    val body = reader.readText()
                    if (body.length !in 1000..2_000_000) error("Hero catalog response size is invalid")
                    cache.writeText(body, Charsets.UTF_8)
                    body
                }
            } finally { connection.disconnect() }
        }
        val root = JSONObject(raw)
        val data = root.optJSONObject("data")
        val records = data?.optJSONArray("records") ?: root.optJSONArray("records") ?: return@synchronized emptyMap()
        val result = LinkedHashMap<String, String>()
        for (i in 0 until records.length()) {
            val record = records.optJSONObject(i) ?: continue
            val item = record.optJSONObject("data") ?: record
            val name = item.optString("name").takeIf { it.isNotBlank() } ?: continue
            val image = item.optString("head").takeIf { it.startsWith("https://") }
                ?: item.optString("squarehead").takeIf { it.startsWith("https://") }
                ?: continue
            result[key(name)] = image
        }
        result
    }

    private fun download(url: String, target: File) {
        val part = File(target.parentFile, target.name + ".part")
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "GameSuite-DraftHelper/1.0")
        }
        try {
            if (connection.responseCode !in 200..299) error("Hero portrait HTTP ${connection.responseCode}")
            if (connection.contentLengthLong > MAX_PORTRAIT_BYTES) error("Hero portrait exceeds the size limit")
            connection.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_PORTRAIT_BYTES) error("Hero portrait exceeds the size limit")
                        output.write(buffer, 0, count)
                    }
                }
            }
        } catch (error: Throwable) {
            part.delete()
            throw error
        } finally { connection.disconnect() }
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
    }

    private fun key(name: String): String = name.lowercase(Locale.ROOT)
        .replace("&", "and").replace(".", "").replace("'", "")
        .replace("-", " ").replace(Regex("\\s+"), " ").trim()
}
