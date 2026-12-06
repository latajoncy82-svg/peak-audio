package com.peakaudio.mobile.download

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer

object MediaExtractorAudioConverter {
  /**
   * Extracts ONLY the audio track from an MP4 video file into a clean `.m4a` container
   * using Android's MediaExtractor + MediaMuxer (no re-encoding, lossless).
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

  /**
   * Combines a video-only MP4 stream (e.g. YouTube adaptive 240p/360p H.264)
   * with an audio stream (e.g. itag 140 M4A) into a single MP4 with sound.
   */
  fun muxVideoAndAudioToMp4(videoFile: File, audioFile: File, targetMp4: File): Boolean {
    val videoExt = MediaExtractor()
    val audioExt = MediaExtractor()
    var muxer: MediaMuxer? = null
    return try {
      videoExt.setDataSource(videoFile.absolutePath)
      audioExt.setDataSource(audioFile.absolutePath)

      var vTrack = -1
      var vFormat: MediaFormat? = null
      for (i in 0 until videoExt.trackCount) {
        val fmt = videoExt.getTrackFormat(i)
        if ((fmt.getString(MediaFormat.KEY_MIME) ?: "").startsWith("video/")) {
          vTrack = i
          vFormat = fmt
          break
        }
      }

      var aTrack = -1
      var aFormat: MediaFormat? = null
      for (i in 0 until audioExt.trackCount) {
        val fmt = audioExt.getTrackFormat(i)
        if ((fmt.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) {
          aTrack = i
          aFormat = fmt
          break
        }
      }

      if (vTrack < 0 || vFormat == null || aTrack < 0 || aFormat == null) {
        return false
      }

      videoExt.selectTrack(vTrack)
      audioExt.selectTrack(aTrack)

      targetMp4.parentFile?.mkdirs()
      if (targetMp4.exists()) targetMp4.delete()

      muxer = MediaMuxer(targetMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      val outVideoIdx = muxer.addTrack(vFormat)
      val outAudioIdx = muxer.addTrack(aFormat)
      muxer.start()

      val buf = ByteBuffer.allocate(512 * 1024)
      val info = MediaCodec.BufferInfo()

      while (true) {
        val size = videoExt.readSampleData(buf, 0)
        if (size < 0) break
        info.offset = 0
        info.size = size
        info.presentationTimeUs = videoExt.sampleTime
        info.flags = videoExt.sampleFlags
        muxer.writeSampleData(outVideoIdx, buf, info)
        videoExt.advance()
      }

      while (true) {
        val size = audioExt.readSampleData(buf, 0)
        if (size < 0) break
        info.offset = 0
        info.size = size
        info.presentationTimeUs = audioExt.sampleTime
        info.flags = audioExt.sampleFlags
        muxer.writeSampleData(outAudioIdx, buf, info)
        audioExt.advance()
      }

      muxer.stop()
      targetMp4.exists() && targetMp4.length() > 2048L
    } catch (_: Exception) {
      runCatching { targetMp4.delete() }
      false
    } finally {
      runCatching { muxer?.release() }
      runCatching { videoExt.release() }
      runCatching { audioExt.release() }
    }
  }

  /**
   * Extracts a single frame from a local video edit at `timeMs` and writes a crisp JPEG cover.
   */
  fun extractFrameToJpeg(videoFile: File, timeMs: Long, targetJpg: File): Boolean {
    val retriever = MediaMetadataRetriever()
    var bmp: Bitmap? = null
    return try {
      retriever.setDataSource(videoFile.absolutePath)
      val timeUs = (timeMs.coerceAtLeast(0L)) * 1000L
      bmp = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_PREVIOUS_SYNC)
      if (bmp == null) return false

      targetJpg.parentFile?.mkdirs()
      FileOutputStream(targetJpg).use { out ->
        bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
      }
      targetJpg.exists() && targetJpg.length() > 512L
    } catch (_: Exception) {
      false
    } finally {
      bmp?.recycle()
      runCatching { retriever.release() }
    }
  }

  /**
   * Extracts `count` evenly spaced small thumbnails from a local video edit for the frame picker strip.
   */
  fun extractFilmstripThumbnails(videoFile: File, count: Int = 8): List<Pair<Long, Bitmap>> {
    val retriever = MediaMetadataRetriever()
    val result = mutableListOf<Pair<Long, Bitmap>>()
    return try {
      retriever.setDataSource(videoFile.absolutePath)
      val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
        ?.toLongOrNull()?.coerceAtLeast(1000L) ?: 10_000L
      val step = (durationMs / count.coerceAtLeast(2))
      for (i in 0 until count) {
        val tMs = (i * step + step / 3).coerceIn(0L, (durationMs - 100L).coerceAtLeast(0L))
        val raw = retriever.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        if (raw != null) {
          val scaled = Bitmap.createScaledBitmap(
            raw,
            160,
            ((raw.height.toFloat() / raw.width.coerceAtLeast(1)) * 160f).toInt().coerceIn(90, 280),
            true,
          )
          if (scaled !== raw) raw.recycle()
          result.add(tMs to scaled)
        }
      }
      result
    } catch (_: Exception) {
      result
    } finally {
      runCatching { retriever.release() }
    }
  }
}
