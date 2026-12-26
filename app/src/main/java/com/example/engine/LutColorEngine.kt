package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.core.graphics.scale
import com.example.data.local.LutProfileEntity
import com.example.security.InputSanitizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

data class ExtractedGradeSummary(
    val lutEntity: LutProfileEntity,
    val sampleFrames: List<Bitmap>,
    val avgWarmth: Float,
    val avgContrast: Float,
    val avgSaturation: Float
)

class LutColorEngine(private val context: Context) {

    enum class BakeResult {
        APPLIED,
        NO_OP,
        SKIPPED_RESOLUTION,
        FAILED
    }

    private fun lutsDirectory(): File = File(context.filesDir, "luts").apply { mkdirs() }

    /**
     * On-device reference video color-grade extractor:
     * Uses hardware-scaled keyframe decoding (API 27+) so 4K Honor 400 videos never allocate
     * full 33MB bitmaps on the heap, then computes shadow/midtone/highlight distributions
     * and generates a reusable 17x17x17 Adobe .cube 3D LUT on disk.
     */
    suspend fun extractLutFromReferenceVideo(
        videoUri: Uri,
        customName: String
    ): ExtractedGradeSummary = withContext(Dispatchers.Default) {
        val retriever = MediaMetadataRetriever()
        val frames = mutableListOf<Bitmap>()
        try {
            retriever.setDataSource(context, videoUri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 5000L

            val sampleCount = 6
            for (i in 0 until sampleCount) {
                val fraction = (i + 0.5f) / sampleCount
                val timeUs = (durationMs * fraction * 1000L).toLong().coerceAtLeast(0L)
                val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(
                        timeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        160,
                        90
                    )
                } else {
                    retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { raw ->
                        val scaled = raw.scale(160, 90)
                        if (scaled != raw) raw.recycle()
                        scaled
                    }
                }
                if (frame != null) {
                    frames.add(frame)
                }
            }
        } finally {
            runCatching { retriever.release() }
        }

        if (frames.isEmpty()) {
            throw IllegalStateException("Could not decode frames from the selected reference video.")
        }

        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var sumSqLuma = 0.0
        var sumLuma = 0.0
        var sumSat = 0.0
        var count = 0

        val bucketR = DoubleArray(5)
        val bucketG = DoubleArray(5)
        val bucketB = DoubleArray(5)
        val bucketCnt = IntArray(5)
        val lumaHistogram = IntArray(256)

        for (bmp in frames) {
            val w = bmp.width
            val h = bmp.height
            val pixels = IntArray(w * h)
            bmp.getPixels(pixels, 0, w, 0, 0, w, h)

            for (pixel in pixels) {
                val r = Color.red(pixel) / 255.0
                val g = Color.green(pixel) / 255.0
                val b = Color.blue(pixel) / 255.0
                val luma = 0.2126 * r + 0.7152 * g + 0.0722 * b
                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                val sat = if (maxC > 0.01) (maxC - minC) / maxC else 0.0

                sumR += r
                sumG += g
                sumB += b
                sumLuma += luma
                sumSqLuma += luma * luma
                sumSat += sat
                count++

                val bucket = (luma * 4.99).toInt().coerceIn(0, 4)
                bucketR[bucket] += r
                bucketG[bucket] += g
                bucketB[bucket] += b
                bucketCnt[bucket]++

                lumaHistogram[(luma * 255).toInt().coerceIn(0, 255)]++
            }
        }

        val meanR = (sumR / count).toFloat()
        val meanG = (sumG / count).toFloat()
        val meanB = (sumB / count).toFloat()
        val meanLuma = (sumLuma / count).toFloat().coerceIn(0.15f, 0.85f)
        val stdLuma = sqrt(max(0.001, (sumSqLuma / count) - (meanLuma * meanLuma))).toFloat()
        val meanSat = (sumSat / count).toFloat()

        val rGain = (meanR / meanLuma).coerceIn(0.80f, 1.32f)
        val gGain = (meanG / meanLuma).coerceIn(0.84f, 1.22f)
        val bGain = (meanB / meanLuma).coerceIn(0.78f, 1.35f)
        val contrastScale = (stdLuma / 0.22f).coerceIn(0.82f, 1.35f)
        val shadowLift = ((percentileLuma(lumaHistogram, count, 0.05f) - 0.04f) * 35f).coerceIn(-16f, 22f)

        val warmth = (rGain - bGain).coerceIn(-0.45f, 0.45f)
        val satBoost = (meanSat / 0.34f).coerceIn(0.70f, 1.35f)

        val matrix = buildColorMatrix(
            rGain = rGain,
            gGain = gGain,
            bGain = bGain,
            contrast = contrastScale,
            saturation = satBoost,
            liftOffset = shadowLift
        )

        val paletteHexes = (0 until 5).map { idx ->
            if (bucketCnt[idx] > 0) {
                val rr = ((bucketR[idx] / bucketCnt[idx]) * 255).toInt().coerceIn(0, 255)
                val gg = ((bucketG[idx] / bucketCnt[idx]) * 255).toInt().coerceIn(0, 255)
                val bb = ((bucketB[idx] / bucketCnt[idx]) * 255).toInt().coerceIn(0, 255)
                String.format(Locale.US, "#%02X%02X%02X", rr, gg, bb)
            } else {
                val gray = (idx * 56 + 18).coerceIn(0, 255)
                String.format(Locale.US, "#%02X%02X%02X", gray, gray, gray)
            }
        }

        val gamma = (0.5f / meanLuma).coerceIn(0.75f, 1.35f)
        val curvePoints = (0..7).map { i ->
            val x = i / 7f
            val lifted = (x.pow(gamma) * contrastScale + (shadowLift / 255f)).coerceIn(0f, 1f)
            String.format(Locale.US, "%.2f", lifted)
        }

        val lutTitle = InputSanitizer.sanitizeFolderName(customName, "Extracted Cinema LUT")
        val cubeFile = writeCube3DLut(
            title = lutTitle,
            rGain = rGain,
            gGain = gGain,
            bGain = bGain,
            contrast = contrastScale,
            gamma = gamma,
            saturation = satBoost,
            lift = shadowLift / 255f
        )

        val entity = LutProfileEntity(
            name = lutTitle,
            sourceType = "EXTRACTED_VIDEO",
            cubeFilePath = cubeFile.absolutePath,
            colorMatrixCsv = matrix.joinToString(",") { String.format(Locale.US, "%.3f", it) },
            paletteHexCsv = paletteHexes.joinToString(","),
            curvePointsCsv = curvePoints.joinToString(","),
            defaultIntensity = 0.85f,
            description = String.format(
                Locale.US,
                "Extracted 17³ 3D LUT • Contrast %.2f× • Warmth %+.0f%%",
                contrastScale,
                warmth * 100f
            )
        )

        ExtractedGradeSummary(
            lutEntity = entity,
            sampleFrames = frames,
            avgWarmth = warmth,
            avgContrast = contrastScale,
            avgSaturation = satBoost
        )
    }

    /**
     * Imports a standard Adobe .cube 3D LUT with strict 4 MB streaming memory cap and
     * LUT_3D_SIZE (2..65) validation to prevent OOM or malformed file crashes.
     */
    suspend fun importCubeLut(uri: Uri, fallbackName: String): LutProfileEntity =
        withContext(Dispatchers.IO) {
            val content = readBoundedUtf8(uri, MAX_CUBE_FILE_BYTES)
            parseCubeContent(content, fallbackName, saveToDisk = true)
        }

    internal fun parseCubeContent(
        content: String,
        fallbackName: String,
        saveToDisk: Boolean
    ): LutProfileEntity {
        if (content.toByteArray(Charsets.UTF_8).size > MAX_CUBE_FILE_BYTES) {
            throw IllegalArgumentException("LUT file exceeds the 4 MB safety limit.")
        }

        var title = InputSanitizer.sanitizeFolderName(fallbackName.removeSuffix(".cube"), "Imported 3D LUT")
        var declaredSize: Int? = null
        val triplets = ArrayList<FloatArray>(4913)

        content.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            when {
                line.startsWith("TITLE", ignoreCase = true) -> {
                    val rawTitle = line.substringAfter("TITLE").trim().trim('"')
                    title = InputSanitizer.sanitizeFolderName(rawTitle, title)
                }
                line.startsWith("LUT_3D_SIZE", ignoreCase = true) -> {
                    val size = line.substringAfter("LUT_3D_SIZE").trim().toIntOrNull()
                    if (size == null || size !in MIN_LUT_3D_SIZE..MAX_LUT_3D_SIZE) {
                        throw IllegalArgumentException("Unsupported LUT_3D_SIZE (must be 2..65).")
                    }
                    declaredSize = size
                }
                else -> {
                    val parts = line.split(Regex("\\s+"))
                    if (parts.size == 3) {
                        val r = parts[0].toFloatOrNull()
                        val g = parts[1].toFloatOrNull()
                        val b = parts[2].toFloatOrNull()
                        if (r != null && g != null && b != null) {
                            if (triplets.size >= MAX_LUT_ENTRIES) {
                                throw IllegalArgumentException("LUT exceeds maximum supported 3D grid entries.")
                            }
                            triplets.add(floatArrayOf(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f)))
                        }
                    }
                }
            }
        }

        if (triplets.size < 8) {
            throw IllegalArgumentException("Invalid .cube file: fewer than 8 color entries found.")
        }

        val cubeSize = declaredSize ?: Math.cbrt(triplets.size.toDouble()).toInt().coerceIn(MIN_LUT_3D_SIZE, MAX_LUT_3D_SIZE)
        val savedPath = if (saveToDisk) {
            val safeFile = File(lutsDirectory(), "imported_${System.currentTimeMillis()}.cube")
            safeFile.writeText(content)
            safeFile.absolutePath
        } else {
            null
        }

        fun sampleDiag(t: Float): FloatArray {
            val i = (t * (cubeSize - 1)).toInt().coerceIn(0, cubeSize - 1)
            val idx = (i * cubeSize * cubeSize + i * cubeSize + i).coerceIn(0, triplets.lastIndex)
            return triplets[idx]
        }

        val black = sampleDiag(0f)
        val mid = sampleDiag(0.5f)
        val white = sampleDiag(1f)

        val rScale = (white[0] - black[0]).coerceIn(0.65f, 1.35f)
        val gScale = (white[1] - black[1]).coerceIn(0.65f, 1.35f)
        val bScale = (white[2] - black[2]).coerceIn(0.65f, 1.35f)
        val lift = ((black[0] + black[1] + black[2]) / 3f) * 40f

        val matrix = buildColorMatrix(
            rGain = (mid[0] / 0.5f).coerceIn(0.75f, 1.30f),
            gGain = (mid[1] / 0.5f).coerceIn(0.75f, 1.30f),
            bGain = (mid[2] / 0.5f).coerceIn(0.75f, 1.30f),
            contrast = ((rScale + gScale + bScale) / 3f).coerceIn(0.80f, 1.30f),
            saturation = 1.05f,
            liftOffset = lift
        )

        val swatches = listOf(0.08f, 0.28f, 0.50f, 0.75f, 0.94f).map { t ->
            val c = sampleDiag(t)
            String.format(
                Locale.US,
                "#%02X%02X%02X",
                (c[0] * 255).toInt().coerceIn(0, 255),
                (c[1] * 255).toInt().coerceIn(0, 255),
                (c[2] * 255).toInt().coerceIn(0, 255)
            )
        }

        val curve = (0..7).map { i ->
            val c = sampleDiag(i / 7f)
            String.format(Locale.US, "%.2f", (c[0] * 0.299f + c[1] * 0.587f + c[2] * 0.114f).coerceIn(0f, 1f))
        }

        return LutProfileEntity(
            name = title,
            sourceType = "IMPORTED_CUBE",
            cubeFilePath = savedPath,
            colorMatrixCsv = matrix.joinToString(",") { String.format(Locale.US, "%.3f", it) },
            paletteHexCsv = swatches.joinToString(","),
            curvePointsCsv = curve.joinToString(","),
            defaultIntensity = 0.85f,
            description = "Imported ${cubeSize}³ Adobe .cube 3D LUT"
        )
    }

    suspend fun exportCubeLutToUri(lut: LutProfileEntity, destinationUri: Uri) =
        withContext(Dispatchers.IO) {
            val confinedFile = lut.cubeFilePath
                ?.takeIf { it.isNotBlank() }
                ?.let { File(it) }
                ?.takeIf { it.exists() && InputSanitizer.isFileConfinedInDir(it, lutsDirectory()) }

            val content = confinedFile?.readText()
                ?: generateCubeFromMatrix(lut.name, parseColorMatrix(lut.colorMatrixCsv, 1.0f))

            context.contentResolver.openOutputStream(destinationUri)?.bufferedWriter()?.use {
                it.write(content)
            } ?: throw IllegalStateException("Unable to open destination file for .cube export.")
        }

    /**
     * Safe LUT bake into a saved JPEG:
     * - rejects files over 24 MP from bounds only, before allocating any bitmap
     * - decodes and grades only after the resolution guard passes
     * - compresses to a verified temp file in cacheDir before touching the destination
     * - preserves EXIF orientation, GPS and key capture metadata from the source image
     * - fails closed and leaves the original file untouched if EXIF preservation fails
     */
    internal suspend fun bakeLutIntoImageUriDetailed(
        imageUri: Uri,
        colorMatrixCsv: String,
        intensity: Float,
        maxPixels: Long = MAX_BAKE_PIXELS
    ): BakeResult = withContext(Dispatchers.Default) {
        if (intensity <= 0.02f) return@withContext BakeResult.NO_OP
        val resolver = context.contentResolver

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsRead = runCatching {
            resolver.openInputStream(imageUri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
                true
            } ?: false
        }.getOrDefault(false)
        if (!boundsRead || bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return@withContext BakeResult.FAILED
        }
        if (!isWithinBakeLimit(bounds.outWidth, bounds.outHeight, maxPixels)) {
            return@withContext BakeResult.SKIPPED_RESOLUTION
        }

        val matrixValues = parseColorMatrix(colorMatrixCsv, intensity)
        val source = runCatching {
            resolver.openInputStream(imageUri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        }.getOrNull() ?: return@withContext BakeResult.FAILED

        val graded = try {
            bakeColorMatrixToBitmap(source, matrixValues)
        } catch (t: Throwable) {
            if (!source.isRecycled) source.recycle()
            return@withContext BakeResult.FAILED
        }

        val tempFile = try {
            File.createTempFile("lut_bake_", ".jpg", context.cacheDir)
        } catch (t: Throwable) {
            if (graded !== source && !graded.isRecycled) graded.recycle()
            if (!source.isRecycled) source.recycle()
            return@withContext BakeResult.FAILED
        }

        try {
            val compressed = tempFile.outputStream().buffered().use { out ->
                graded.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            if (!compressed || tempFile.length() <= 0L) {
                return@withContext BakeResult.FAILED
            }

            if (!preserveExifMetadata(imageUri, tempFile)) {
                return@withContext BakeResult.FAILED
            }

            val wrote = runCatching {
                resolver.openOutputStream(imageUri, "wt")?.use { out ->
                    tempFile.inputStream().buffered().use { input ->
                        input.copyTo(out)
                    }
                    true
                } ?: false
            }.getOrDefault(false)
            if (wrote) BakeResult.APPLIED else BakeResult.FAILED
        } catch (t: Throwable) {
            BakeResult.FAILED
        } finally {
            runCatching { if (tempFile.exists()) tempFile.delete() }
            if (graded !== source && !graded.isRecycled) graded.recycle()
            if (!source.isRecycled) source.recycle()
        }
    }

    private fun preserveExifMetadata(sourceUri: Uri, targetFile: File): Boolean {
        return runCatching {
            val sourceExif = context.contentResolver.openInputStream(sourceUri)?.use { stream ->
                ExifInterface(stream)
            } ?: return false
            val targetExif = ExifInterface(targetFile.absolutePath)
            for (tag in PRESERVED_EXIF_TAGS) {
                val value = sourceExif.getAttribute(tag)
                if (!value.isNullOrBlank()) {
                    targetExif.setAttribute(tag, value)
                }
            }
            targetExif.saveAttributes()
            true
        }.getOrDefault(false)
    }

    fun deleteConfinedCubeFile(cubeFilePath: String?) {
        val candidate = cubeFilePath?.takeIf { it.isNotBlank() }?.let { File(it) } ?: return
        if (InputSanitizer.isFileConfinedInDir(candidate, lutsDirectory()) && candidate.exists()) {
            runCatching { candidate.delete() }
        }
    }

    private fun readBoundedUtf8(uri: Uri, maxBytes: Long): String {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Could not read selected .cube file.")
        input.use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val read = stream.read(buf)
                if (read == -1) break
                total += read
                if (total > maxBytes) {
                    throw IllegalArgumentException("Selected file exceeds the 4 MB .cube import limit.")
                }
                out.write(buf, 0, read)
            }
            return out.toString(Charsets.UTF_8.name())
        }
    }

    private fun writeCube3DLut(
        title: String,
        rGain: Float,
        gGain: Float,
        bGain: Float,
        contrast: Float,
        gamma: Float,
        saturation: Float,
        lift: Float
    ): File {
        val file = File(lutsDirectory(), "extracted_${System.currentTimeMillis()}.cube")
        val size = 17
        val sb = StringBuilder(size * size * size * 26)
        sb.appendLine("# Generated on-device by CineReel Pro Color Lab")
        sb.appendLine("TITLE \"$title\"")
        sb.appendLine("LUT_3D_SIZE $size")
        sb.appendLine("DOMAIN_MIN 0.0 0.0 0.0")
        sb.appendLine("DOMAIN_MAX 1.0 1.0 1.0")

        for (bi in 0 until size) {
            val bIn = bi.toFloat() / (size - 1)
            for (gi in 0 until size) {
                val gIn = gi.toFloat() / (size - 1)
                for (ri in 0 until size) {
                    val rIn = ri.toFloat() / (size - 1)
                    var r = ((rIn.pow(gamma) - 0.5f) * contrast + 0.5f + lift) * rGain
                    var g = ((gIn.pow(gamma) - 0.5f) * contrast + 0.5f + lift) * gGain
                    var b = ((bIn.pow(gamma) - 0.5f) * contrast + 0.5f + lift) * bGain
                    val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                    r = (luma + (r - luma) * saturation).coerceIn(0f, 1f)
                    g = (luma + (g - luma) * saturation).coerceIn(0f, 1f)
                    b = (luma + (b - luma) * saturation).coerceIn(0f, 1f)
                    sb.append(String.format(Locale.US, "%.5f %.5f %.5f\n", r, g, b))
                }
            }
        }
        file.writeText(sb.toString())
        return file
    }

    private fun generateCubeFromMatrix(title: String, m: FloatArray): String {
        val size = 17
        val sb = StringBuilder()
        sb.appendLine("TITLE \"${InputSanitizer.sanitizeFolderName(title, "CineReel_LUT")}\"")
        sb.appendLine("LUT_3D_SIZE $size")
        for (bi in 0 until size) {
            val b = bi.toFloat() / (size - 1)
            for (gi in 0 until size) {
                val g = gi.toFloat() / (size - 1)
                for (ri in 0 until size) {
                    val r = ri.toFloat() / (size - 1)
                    val ro = (m[0] * r + m[1] * g + m[2] * b + m[4] / 255f).coerceIn(0f, 1f)
                    val go = (m[5] * r + m[6] * g + m[7] * b + m[9] / 255f).coerceIn(0f, 1f)
                    val bo = (m[10] * r + m[11] * g + m[12] * b + m[14] / 255f).coerceIn(0f, 1f)
                    sb.append(String.format(Locale.US, "%.5f %.5f %.5f\n", ro, go, bo))
                }
            }
        }
        return sb.toString()
    }

    private fun buildColorMatrix(
        rGain: Float,
        gGain: Float,
        bGain: Float,
        contrast: Float,
        saturation: Float,
        liftOffset: Float
    ): FloatArray {
        val invSat = 1f - saturation
        val sr = 0.2126f * invSat
        val sg = 0.7152f * invSat
        val sb = 0.0722f * invSat
        val translate = (-0.5f * contrast + 0.5f) * 255f + liftOffset
        return floatArrayOf(
            (sr + saturation) * rGain * contrast, sg * rGain * contrast, sb * rGain * contrast, 0f, translate,
            sr * gGain * contrast, (sg + saturation) * gGain * contrast, sb * gGain * contrast, 0f, translate,
            sr * bGain * contrast, sg * bGain * contrast, (sb + saturation) * bGain * contrast, 0f, translate,
            0f, 0f, 0f, 1f, 0f
        )
    }

    private fun percentileLuma(histogram: IntArray, total: Int, p: Float): Float {
        val target = (total * p).toInt()
        var acc = 0
        for (i in histogram.indices) {
            acc += histogram[i]
            if (acc >= target) return i / 255f
        }
        return 0.05f
    }

    companion object {
        const val MAX_CUBE_FILE_BYTES = 4L * 1024L * 1024L // 4 MB safety cap
        const val MIN_LUT_3D_SIZE = 2
        const val MAX_LUT_3D_SIZE = 65
        const val MAX_LUT_ENTRIES = 65 * 65 * 65
        const val MAX_BAKE_PIXELS = 24_000_000L // 24 MP guard (~288 MB peak at 12 B/px)

        private val PRESERVED_EXIF_TAGS = listOf(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.TAG_DATETIME,
            ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_EXPOSURE_TIME,
            ExifInterface.TAG_F_NUMBER,
            @Suppress("DEPRECATION")
            ExifInterface.TAG_ISO_SPEED_RATINGS,
            ExifInterface.TAG_FOCAL_LENGTH,
            ExifInterface.TAG_FLASH,
            ExifInterface.TAG_WHITE_BALANCE,
            ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
            ExifInterface.TAG_METERING_MODE,
            ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_ALTITUDE,
            ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_TIMESTAMP,
            ExifInterface.TAG_GPS_DATESTAMP
        )

        internal fun isWithinBakeLimit(
            width: Int,
            height: Int,
            maxPixels: Long = MAX_BAKE_PIXELS
        ): Boolean = width > 0 && height > 0 && width.toLong() * height.toLong() <= maxPixels

        fun parseColorMatrix(csv: String, intensity: Float): FloatArray {
            val identity = floatArrayOf(
                1f, 0f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f, 0f,
                0f, 0f, 1f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
            val parsed = csv.split(",").mapNotNull { it.trim().toFloatOrNull() }
            if (parsed.size != 20) return identity
            val t = intensity.coerceIn(0f, 1f)
            return FloatArray(20) { i ->
                identity[i] + (parsed[i] - identity[i]) * t
            }
        }

        fun bakeColorMatrixToBitmap(source: Bitmap, matrixValues: FloatArray): Bitmap {
            if (matrixValues.size != 20) return source
            val w = source.width
            val h = source.height
            val pixels = IntArray(w * h)
            source.getPixels(pixels, 0, w, 0, 0, w, h)
            for (i in pixels.indices) {
                val px = pixels[i]
                val a = (px ushr 24) and 0xFF
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF

                val nr = (matrixValues[0] * r + matrixValues[1] * g + matrixValues[2] * b + matrixValues[3] * a + matrixValues[4]).toInt().coerceIn(0, 255)
                val ng = (matrixValues[5] * r + matrixValues[6] * g + matrixValues[7] * b + matrixValues[8] * a + matrixValues[9]).toInt().coerceIn(0, 255)
                val nb = (matrixValues[10] * r + matrixValues[11] * g + matrixValues[12] * b + matrixValues[13] * a + matrixValues[14]).toInt().coerceIn(0, 255)
                val na = (matrixValues[15] * r + matrixValues[16] * g + matrixValues[17] * b + matrixValues[18] * a + matrixValues[19]).toInt().coerceIn(0, 255)
                pixels[i] = (na shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
            val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            output.setPixels(pixels, 0, w, 0, 0, w, h)
            return output
        }

        fun parseCurvePoints(csv: String): List<Float> {
            val pts = csv.split(",").mapNotNull { it.trim().toFloatOrNull() }
            return if (pts.size >= 4) pts else listOf(0f, 0.14f, 0.29f, 0.44f, 0.58f, 0.73f, 0.87f, 1f)
        }
    }
}
