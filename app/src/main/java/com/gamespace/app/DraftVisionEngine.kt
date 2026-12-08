package com.gamespace.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.zip.ZipInputStream
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Offline MLBB draft hero recognition.
 * Capture is supplied by DraftCaptureService (Shizuku screencap); this class only
 * analyses the resulting bitmap and never interacts with the game or injects input.
 */
object DraftVisionEngine {
    data class Detection(
        val side: String,
        val slot: Int,
        val heroName: String?,
        val confidence: Float,
        val accepted: Boolean,
        val reason: String
    )

    data class Result(val detections: List<Detection>, val modelReady: Boolean, val elapsedMs: Long)

    // INT8 exists on Hugging Face; the GitHub v1.1.0 release is FP32 and must never be used as its fallback.
    private const val MODEL_URL = "https://huggingface.co/sansaks/mlbb-hero-vision/resolve/main/hero_student_int8.onnx"
    private const val HF_ROOT = "https://huggingface.co/sansaks/mlbb-hero-vision/resolve/main/"
    private const val RELEASE_ROOT = "https://github.com/sansaks-jpg/mlbb-hero-vision/releases/download/v1.1.0/"
    private const val MAX_MODEL_BYTES = 90L * 1024L * 1024L
    private const val MAX_DOWNLOAD_ATTEMPTS = 2

    private val lock = Any()
    @Volatile private var session: OrtSession? = null
    @Volatile private var sessionOptions: OrtSession.SessionOptions? = null
    @Volatile private var labels: List<String>? = null
    @Volatile private var prototypes: Array<FloatArray>? = null
    @Volatile private var prototypeHeroes: List<String>? = null
    private var environment: OrtEnvironment? = null

    fun analyze(context: Context, bitmap: Bitmap, onProgress: (String) -> Unit = {}): Result = synchronized(lock) {
        require(bitmap.width >= 640 && bitmap.height >= 360) { "Screenshot terlalu kecil untuk membaca slot draft." }
        require(bitmap.width.toFloat() / bitmap.height.toFloat() in 1.45f..2.35f) { "Screenshot harus berupa layar landscape MLBB." }
        val started = System.currentTimeMillis()
        onProgress("MEMUAT MLBB HERO VISION · MODEL + INDEX")
        ensureReady(context.applicationContext, onProgress)
        val currentSession = session ?: error("Model vision belum siap.")
        val classLabels = labels ?: error("Label model tidak tersedia.")
        val db = prototypes ?: error("Index visual hero tidak tersedia.")
        val dbHeroes = prototypeHeroes ?: error("Metadata index visual tidak tersedia.")

        val detections = ArrayList<Detection>(10)
        val slotRects = sideSlotRects(bitmap.width, bitmap.height)
        for ((side, slot, rect) in slotRects) {
            onProgress("AI HERO VISION · SLOT ${detections.size + 1}/10")
            val crop = safeCrop(bitmap, rect)
            if (crop == null) {
                detections += Detection(side, slot, null, 0f, false, "slot_out_of_bounds")
                continue
            }
            try {
                detections += classify(currentSession, classLabels, db, dbHeroes, crop, side, slot)
            } finally {
                if (crop !== bitmap && !crop.isRecycled) crop.recycle()
            }
        }
        Result(detections, true, System.currentTimeMillis() - started)
    }

    /** Release the ONNX session after the Activity's inference worker has fully stopped. */
    fun release() = synchronized(lock) {
        runCatching { session?.close() }
        runCatching { sessionOptions?.close() }
        session = null
        sessionOptions = null
        labels = null
        prototypes = null
        prototypeHeroes = null
        // OrtEnvironment is a process-wide singleton shared with other ONNX users; do not close it.
    }

    private fun ensureReady(context: Context, onProgress: (String) -> Unit) = synchronized(lock) {
        if (session != null && labels != null && prototypes != null && prototypeHeroes != null) return@synchronized
        val dir = File(context.filesDir, "draft-vision-v1.1").apply { mkdirs() }
        val model = downloadIfNeeded(File(dir, "hero_student_int8.onnx"), listOf(MODEL_URL), 30L * 1024L * 1024L, MAX_MODEL_BYTES, "MODEL INT8", onProgress)
        val labelFile = downloadIfNeeded(File(dir, "hero_student_labels.json"), listOf(HF_ROOT + "hero_student_labels.json", RELEASE_ROOT + "hero_student_labels.json"), 500L, 256L * 1024L, "LABELS", onProgress)
        val dbFile = downloadIfNeeded(File(dir, "hero_student_db.npz"), listOf(HF_ROOT + "hero_student_db.npz", RELEASE_ROOT + "hero_student_db.npz"), 100_000L, 12L * 1024L * 1024L, "VISUAL INDEX", onProgress)
        val metaFile = downloadIfNeeded(File(dir, "hero_student_meta.json"), listOf(HF_ROOT + "hero_student_meta.json", RELEASE_ROOT + "hero_student_meta.json"), 20_000L, 2L * 1024L * 1024L, "INDEX METADATA", onProgress)

        val loadedLabels = JSONArray(labelFile.readText(Charsets.UTF_8)).let { array ->
            (0 until array.length()).map { array.getString(it) }
        }
        val meta = JSONArray(metaFile.readText(Charsets.UTF_8))
        val heroNames = (0 until meta.length()).map { meta.getJSONObject(it).optString("hero", "") }
        val matrix = readNpzVectors(dbFile)
        require(matrix.size == heroNames.size && matrix.isNotEmpty()) { "Index model dan metadata tidak cocok." }
        require(loadedLabels.size >= 2) { "Label model tidak lengkap." }

        val env = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val loadedSession = try {
            env.createSession(model.absolutePath, options)
        } catch (error: Throwable) {
            runCatching { options.close() }
            throw error
        }
        environment = env
        sessionOptions = options
        labels = loadedLabels
        prototypes = matrix
        prototypeHeroes = heroNames
        session = loadedSession
    }

    private fun downloadIfNeeded(
        file: File,
        sources: List<String>,
        minBytes: Long,
        maxBytes: Long,
        label: String,
        onProgress: (String) -> Unit
    ): File {
        if (file.isFile && file.length() in minBytes..maxBytes) {
            onProgress("$label · CACHE READY")
            return file
        }
        file.delete()
        val part = File(file.parentFile, file.name + ".part")
        val failures = ArrayList<String>()
        for (source in sources) {
            repeat(MAX_DOWNLOAD_ATTEMPTS) { attempt ->
                part.delete()
                var connection: HttpURLConnection? = null
                try {
                    connection = (URL(source).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 20_000
                        readTimeout = 180_000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "GameSuite-DraftVision/1.0")
                    }
                    connection.connect()
                    val code = connection.responseCode
                    if (code !in 200..299) error("HTTP $code")
                    val expected = connection.contentLengthLong
                    if (expected > maxBytes) error("file exceeds max size")
                    var total = 0L
                    var nextProgress = 0
                    connection.inputStream.use { input ->
                        part.outputStream().use { output ->
                            val buffer = ByteArray(256 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                                if (total > maxBytes) error("download exceeds max size")
                                output.write(buffer, 0, count)
                                if (expected > 0L) {
                                    val percent = ((total * 100L) / expected).toInt().coerceIn(0, 100)
                                    if (percent >= nextProgress) {
                                        onProgress("$label · $percent%")
                                        nextProgress = percent + 5
                                    }
                                } else if (total / (1024L * 1024L) > nextProgress.toLong()) {
                                    onProgress("$label · ${total / (1024L * 1024L)} MB")
                                    nextProgress = (total / (1024L * 1024L)).toInt()
                                }
                            }
                            output.flush()
                        }
                    }
                    if (expected > 0L && total != expected) error("incomplete download ($total/$expected bytes)")
                    if (total !in minBytes..maxBytes) error("unexpected artifact size ($total bytes)")
                    if (!part.renameTo(file)) {
                        part.copyTo(file, overwrite = true)
                        part.delete()
                    }
                    onProgress("$label · READY")
                    return file
                } catch (error: Throwable) {
                    failures += "${source.substringBefore("/resolve/").substringAfter("https://")}: ${error.message ?: "download failed"}"
                    part.delete()
                } finally {
                    connection?.disconnect()
                }
            }
        }
        error("All model sources failed after bounded retries: ${failures.take(4).joinToString("; ")}")
    }

    /**
     * MLBB landscape draft pick layout: five player portraits are stacked on
     * each outer team rail. Coordinates are normalized to the captured frame.
     * Crops are deliberately tight so the model sees portrait art, not player text.
     */
    private fun sideSlotRects(width: Int, height: Int): List<Triple<String, Int, Rect>> {
        val cropSize = (min(width * 0.145f, height * 0.145f)).toInt().coerceAtLeast(48)
        val centerY = listOf(0.205f, 0.352f, 0.499f, 0.646f, 0.793f)
        val centers = listOf("ALLY" to 0.075f, "ENEMY" to 0.925f)
        val output = ArrayList<Triple<String, Int, Rect>>(10)
        centers.forEach { (side, cx) ->
            centerY.forEachIndexed { index, cy ->
                val centerX = (width * cx).toInt()
                val y = (height * cy).toInt()
                val half = cropSize / 2
                output += Triple(
                    side,
                    index + 1,
                    Rect(centerX - half, y - half, centerX + half, y + half)
                )
            }
        }
        return output
    }

    private fun safeCrop(source: Bitmap, requested: Rect): Bitmap? {
        val bounds = Rect(0, 0, source.width, source.height)
        val crop = Rect(requested).apply { intersect(bounds) }
        if (crop.width() < 32 || crop.height() < 32) return null
        return Bitmap.createBitmap(source, crop.left, crop.top, crop.width(), crop.height())
    }

    private fun classify(
        currentSession: OrtSession,
        classLabels: List<String>,
        db: Array<FloatArray>,
        dbHeroes: List<String>,
        crop: Bitmap,
        side: String,
        slot: Int
    ): Detection {
        val scaled = Bitmap.createScaledBitmap(crop, 224, 224, true)
        val input = FloatArray(3 * 224 * 224)
        val pixels = IntArray(224 * 224)
        scaled.getPixels(pixels, 0, 224, 0, 0, 224, 224)
        if (scaled !== crop) scaled.recycle()
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        val plane = 224 * 224
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val r = ((pixel shr 16) and 255) / 255f
            val g = ((pixel shr 8) and 255) / 255f
            val b = (pixel and 255) / 255f
            input[i] = (r - mean[0]) / std[0]
            input[plane + i] = (g - mean[1]) / std[1]
            input[2 * plane + i] = (b - mean[2]) / std[2]
        }

        val env = environment ?: OrtEnvironment.getEnvironment()
        val tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, 3, 224, 224))
        val outputs = currentSession.run(mapOf("pixel_values" to tensor))
        val logits: FloatArray
        val embedding: FloatArray
        try {
            val names = currentSession.outputNames.toList()
            val logitIndex = names.indexOfFirst { it.contains("logit", true) }.let { if (it >= 0) it else 1 }
            val embeddingIndex = names.indexOfFirst { it.contains("embedding", true) }.let { if (it >= 0) it else 0 }
            logits = flattenFirst(outputs[logitIndex].value)
            embedding = flattenFirst(outputs[embeddingIndex].value)
        } finally {
            outputs.close()
            tensor.close()
        }
        if (logits.size != classLabels.size) return Detection(side, slot, null, 0f, false, "model_label_dimension_mismatch")

        val probabilities = softmax(logits)
        val order = probabilities.indices.sortedByDescending { probabilities[it] }
        val best = order.first()
        val second = order.getOrNull(1) ?: best
        val confidence = probabilities[best]
        val margin = confidence - probabilities[second]
        val protoCos = logits[best] / 18f
        val entropy = probabilities.sumOf { p -> if (p <= 0f) 0.0 else (-p * ln(p.toDouble())) }

        var dbTop1 = Float.NEGATIVE_INFINITY
        var dbHero = ""
        val embeddingNorm = sqrt(embedding.sumOf { it.toDouble() * it.toDouble() }).toFloat()
        val count = min(db.size, dbHeroes.size)
        if (embedding.size != 768 || embeddingNorm <= 1e-6f) {
            return Detection(side, slot, null, confidence, false, "invalid_visual_embedding")
        }
        for (row in 0 until count) {
            val vector = db[row]
            if (vector.size != embedding.size) continue
            var dot = 0f
            var vectorNormSquared = 0.0
            for (i in embedding.indices) {
                dot += vector[i] * embedding[i]
                vectorNormSquared += vector[i].toDouble() * vector[i].toDouble()
            }
            val vectorNorm = sqrt(vectorNormSquared).toFloat()
            if (vectorNorm <= 1e-6f) continue
            val cosine = dot / (embeddingNorm * vectorNorm)
            if (cosine > dbTop1) {
                dbTop1 = cosine
                dbHero = dbHeroes[row]
            }
        }

        val rawName = classLabels[best]
        val mappedName = DraftHeroDatabase.all.firstOrNull { sameHeroName(it.name, rawName) }?.name
        val reasons = ArrayList<String>()
        if (rawName.equals("EMPTY_OR_UNKNOWN", true)) reasons += "empty_or_unknown"
        if (confidence < 0.52f) reasons += "confidence_below_0.52"
        if (margin < 0.30f) reasons += "ambiguous_top_two"
        if (protoCos < 0.27f) reasons += "weak_class_prototype"
        if (dbTop1 < 0.885f) reasons += "weak_visual_retrieval"
        if (entropy > 2.75) reasons += "high_prediction_entropy"
        if (mappedName == null) reasons += "hero_not_in_current_133_hero_database"
        if (dbHero.isNotBlank() && mappedName != null && !sameHeroName(dbHero, mappedName)) reasons += "classifier_retrieval_disagreement"
        val accepted = reasons.isEmpty()
        return Detection(side, slot, if (accepted) mappedName else null, confidence, accepted, if (accepted) "accepted" else reasons.joinToString("+") )
    }

    private fun sameHeroName(a: String, b: String): Boolean {
        fun norm(value: String) = value.lowercase().replace("&", "and").replace(".", "")
            .replace("'", "").replace("-", " ").replace(Regex("\\s+"), " ").trim()
        return norm(a) == norm(b)
    }

    private fun flattenFirst(value: Any): FloatArray {
        return when (value) {
            is Array<*> -> {
                val first = value.firstOrNull() ?: return FloatArray(0)
                when (first) {
                    is FloatArray -> first
                    is Array<*> -> flattenFirst(first)
                    else -> FloatArray(0)
                }
            }
            is FloatArray -> value
            else -> FloatArray(0)
        }
    }

    private fun softmax(values: FloatArray): FloatArray {
        val maxValue = values.maxOrNull() ?: 0f
        val exps = FloatArray(values.size) { exp((values[it] - maxValue).toDouble()).toFloat() }
        val sum = exps.sum().coerceAtLeast(1e-12f)
        return FloatArray(values.size) { exps[it] / sum }
    }

    /** Read the float16 `vectors` array from the model's NumPy .npz retrieval index. */
    private fun readNpzVectors(file: File): Array<FloatArray> {
        val bytes = ZipInputStream(file.inputStream().buffered()).use { zip ->
            var found: ByteArray? = null
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == "vectors.npy") {
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = zip.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                    }
                    found = out.toByteArray()
                    break
                }
            }
            found ?: error("vectors.npy tidak ditemukan di retrieval index.")
        }
        require(bytes.size > 16) { "Retrieval index kosong." }
        val headerLength = ((bytes[8].toInt() and 0xff) or ((bytes[9].toInt() and 0xff) shl 8))
        val dataOffset = 10 + headerLength
        val header = String(bytes, 10, headerLength, Charsets.US_ASCII)
        require(header.contains("f2") && header.contains("768")) { "Format retrieval index tidak didukung: $header" }
        val shapeMatch = Regex("\\((\\d+)\\s*,\\s*(\\d+)\\s*\\)").find(header)
            ?: error("Dimensi retrieval index tidak terbaca.")
        val rows = shapeMatch.groupValues[1].toInt()
        val cols = shapeMatch.groupValues[2].toInt()
        require(cols == 768 && rows in 1..10000 && dataOffset + rows * cols * 2 <= bytes.size) { "Dimensi retrieval index tidak valid." }
        val buffer = ByteBuffer.wrap(bytes, dataOffset, rows * cols * 2).order(ByteOrder.LITTLE_ENDIAN)
        return Array(rows) { FloatArray(cols) { halfToFloat(buffer.short) } }
    }

    private fun halfToFloat(bits: Short): Float {
        val h = bits.toInt() and 0xffff
        val sign = (h and 0x8000) shl 16
        var exponent = (h ushr 10) and 0x1f
        var mantissa = h and 0x03ff
        val f = when (exponent) {
            0 -> if (mantissa == 0) sign else {
                exponent = 1
                while ((mantissa and 0x0400) == 0) { mantissa = mantissa shl 1; exponent-- }
                mantissa = mantissa and 0x03ff
                sign or ((exponent + 112) shl 23) or (mantissa shl 13)
            }
            31 -> sign or 0x7f800000 or (mantissa shl 13)
            else -> sign or ((exponent + 112) shl 23) or (mantissa shl 13)
        }
        return java.lang.Float.intBitsToFloat(f)
    }
}
