package com.example.engine

import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class MediaProbeResult(
  val width: Int = 0,
  val height: Int = 0,
  val rotationDegrees: Int = 0,
  val codecMime: String = "",
  val bitrateBitsPerSecond: Int = 0,
  val frameRate: Float = 0f,
  val durationMs: Long = 0L,
  val colourTransfer: Int = -1,
  val colourStandard: Int = -1,
  val audioSampleRate: Int = 0,
  val audioChannelCount: Int = 0,
  val audioBitrateBitsPerSecond: Int = 0,
  val byteSize: Long = 0L,
)

class MediaProbe(private val context: Context) {

  suspend fun probeVideo(uri: Uri): MediaProbeResult = withContext(Dispatchers.IO) {
    val retriever = MediaMetadataRetriever()
    var rawWidth = 0
    var rawHeight = 0
    var rotationDegrees = 0
    var durationMs = 0L
    var bitrate = 0
    var codecMime = ""
    var frameRate = 0f
    var colourTransfer = -1
    var colourStandard = -1
    var audioSampleRate = 0
    var audioChannelCount = 0
    var audioBitrate = 0

    try {
      retriever.setDataSource(context, uri)

      rawWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
        ?.toIntOrNull() ?: 0
      rawHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
        ?.toIntOrNull() ?: 0
      rotationDegrees = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
        ?.toIntOrNull() ?: 0
      durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
        ?.toLongOrNull() ?: 0L
      bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
        ?.toIntOrNull() ?: 0
      codecMime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE) ?: ""
      val captureFrameRate = retriever
        .extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
        ?.toFloatOrNull() ?: 0f
      val frameCount = retriever
        .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)
        ?.toLongOrNull() ?: 0L
      frameRate = when {
        captureFrameRate > 0f -> captureFrameRate
        frameCount > 0L && durationMs > 0L -> frameCount * 1000f / durationMs
        else -> 0f
      }
    } catch (_: Throwable) {
      // Leave defaults when metadata retrieval fails.
    } finally {
      runCatching { retriever.release() }
    }

    val extractor = MediaExtractor()
    try {
      extractor.setDataSource(context, uri, null)
      for (index in 0 until extractor.trackCount) {
        val format = runCatching { extractor.getTrackFormat(index) }.getOrNull() ?: continue
        val mime = runCatching { format.getString(MediaFormat.KEY_MIME) }.getOrNull() ?: ""
        when {
          mime.startsWith("video/") -> {
            if (codecMime.isEmpty()) codecMime = mime
            colourTransfer = runCatching { format.getInteger(MediaFormat.KEY_COLOR_TRANSFER) }
              .getOrDefault(-1)
            colourStandard = runCatching { format.getInteger(MediaFormat.KEY_COLOR_STANDARD) }
              .getOrDefault(-1)
            if (bitrate == 0) {
              bitrate = runCatching { format.getInteger(MediaFormat.KEY_BIT_RATE) }.getOrDefault(0)
            }
          }
          mime.startsWith("audio/") -> {
            audioSampleRate = runCatching { format.getInteger(MediaFormat.KEY_SAMPLE_RATE) }
              .getOrDefault(0)
            audioChannelCount = runCatching { format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }
              .getOrDefault(0)
            audioBitrate = runCatching { format.getInteger(MediaFormat.KEY_BIT_RATE) }
              .getOrDefault(0)
          }
        }
      }
    } catch (_: Throwable) {
      // Leave extractor-derived fields at their defaults.
    } finally {
      runCatching { extractor.release() }
    }

    val (displayWidth, displayHeight) = displayDimensions(rawWidth, rawHeight, rotationDegrees)

    MediaProbeResult(
      width = displayWidth,
      height = displayHeight,
      rotationDegrees = rotationDegrees,
      codecMime = codecMime,
      bitrateBitsPerSecond = bitrate,
      frameRate = frameRate,
      durationMs = durationMs,
      colourTransfer = colourTransfer,
      colourStandard = colourStandard,
      audioSampleRate = audioSampleRate,
      audioChannelCount = audioChannelCount,
      audioBitrateBitsPerSecond = audioBitrate,
      byteSize = readByteSize(uri),
    )
  }

  suspend fun probePhoto(uri: Uri): MediaProbeResult = withContext(Dispatchers.IO) {
    var rawWidth = 0
    var rawHeight = 0
    var rotationDegrees = 0

    runCatching {
      val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, options)
      }
      rawWidth = options.outWidth.coerceAtLeast(0)
      rawHeight = options.outHeight.coerceAtLeast(0)
    }

    runCatching {
      context.contentResolver.openInputStream(uri)?.use { stream ->
        val exif = ExifInterface(stream)
        rotationDegrees = exifRotationDegrees(
          exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL),
        )
      }
    }

    val (displayWidth, displayHeight) = displayDimensions(rawWidth, rawHeight, rotationDegrees)

    MediaProbeResult(
      width = displayWidth,
      height = displayHeight,
      rotationDegrees = rotationDegrees,
      codecMime = "image/*",
      byteSize = readByteSize(uri),
    )
  }

  private fun exifRotationDegrees(orientation: Int): Int = when (orientation) {
    ExifInterface.ORIENTATION_ROTATE_90,
    ExifInterface.ORIENTATION_TRANSPOSE,
    -> 90
    ExifInterface.ORIENTATION_ROTATE_180 -> 180
    ExifInterface.ORIENTATION_ROTATE_270,
    ExifInterface.ORIENTATION_TRANSVERSE,
    -> 270
    else -> 0
  }

  private fun readByteSize(uri: Uri): Long {
    if (uri.scheme == "file") {
      val path = uri.path
      if (path != null) {
        val length = runCatching { File(path).length() }.getOrDefault(0L)
        if (length > 0L) return length
      }
    }
    runCatching {
      context.contentResolver.query(
        uri,
        arrayOf(OpenableColumns.SIZE),
        null,
        null,
        null,
      )?.use { cursor ->
        val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
        if (sizeIndex >= 0 && cursor.moveToFirst() && !cursor.isNull(sizeIndex)) {
          return cursor.getLong(sizeIndex)
        }
      }
    }
    runCatching {
      context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { descriptor ->
        if (descriptor.length >= 0L) return descriptor.length
      }
    }
    return 0L
  }

  companion object {
    internal fun hdrLabelFor(colourTransfer: Int): String = when (colourTransfer) {
      MediaFormat.COLOR_TRANSFER_HLG -> "HLG 10"
      MediaFormat.COLOR_TRANSFER_ST2084 -> "HDR10"
      else -> "SDR"
    }

    internal fun formatAudioSummary(channels: Int, sampleRateHz: Int): String =
      if (channels > 0 && sampleRateHz > 0) "${channels}ch ${sampleRateHz}Hz" else "Unknown"

    internal fun displayDimensions(
      rawWidth: Int,
      rawHeight: Int,
      rotationDegrees: Int,
    ): Pair<Int, Int> {
      val normalized = ((rotationDegrees % 360) + 360) % 360
      return if (normalized == 90 || normalized == 270) {
        rawHeight to rawWidth
      } else {
        rawWidth to rawHeight
      }
    }
  }
}
