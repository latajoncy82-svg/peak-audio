package com.peakaudio.mobile.download

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

object MediaExtractorAudioConverter {
  /**
   * Extracts ONLY the audio track from an MP4 video file into a clean `.m4a` container
   * using Android's hardware-accelerated MediaExtractor + MediaMuxer (no re-encoding, lossless).
   * Returns true if conversion succeeded and wrote a valid non-empty output file.
   */
  fun demuxMp4AudioToM4a(sourceMp4: File, targetM4a: File): Boolean {
    val extractor = MediaExtractor()
    var muxer: MediaMuxer? = null
    return try {
      extractor.setDataSource(sourceMp4.absolutePath)
      var audioTrackIndex = -1
      var audioFormat: MediaFormat? = null
      for (i in 0 until extractor.trackCount) {
        val format = extractor.getTrackFormat(i)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
        if (mime.startsWith("audio/")) {
          audioTrackIndex = i
          audioFormat = format
          break
        }
      }
      if (audioTrackIndex < 0 || audioFormat == null) {
        return false
      }

      extractor.selectTrack(audioTrackIndex)
      targetM4a.parentFile?.mkdirs()
      if (targetM4a.exists()) targetM4a.delete()

      muxer = MediaMuxer(targetM4a.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      val muxTrackIndex = muxer.addTrack(audioFormat)
      muxer.start()

      val maxInputSize = if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
        audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(128 * 1024)
      } else {
        256 * 1024
      }
      val buffer = ByteBuffer.allocate(maxInputSize)
      val bufferInfo = MediaCodec.BufferInfo()

      while (true) {
        val sampleSize = extractor.readSampleData(buffer, 0)
        if (sampleSize < 0) break
        bufferInfo.offset = 0
        bufferInfo.size = sampleSize
        bufferInfo.presentationTimeUs = extractor.sampleTime
        bufferInfo.flags = extractor.sampleFlags
        muxer.writeSampleData(muxTrackIndex, buffer, bufferInfo)
        extractor.advance()
      }

      muxer.stop()
      targetM4a.exists() && targetM4a.length() > 1024L
    } catch (_: Exception) {
      runCatching { targetM4a.delete() }
      false
    } finally {
      runCatching { muxer?.release() }
      runCatching { extractor.release() }
    }
  }
}
