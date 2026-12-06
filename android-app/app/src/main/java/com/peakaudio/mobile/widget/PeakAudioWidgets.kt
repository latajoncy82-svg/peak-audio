package com.peakaudio.mobile.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.os.Build
import android.widget.RemoteViews
import com.peakaudio.mobile.MainActivity
import com.peakaudio.mobile.R
import com.peakaudio.mobile.nativecore.RustCoreBridge
import com.peakaudio.mobile.player.PeakAudioPlaybackService
import java.io.File

object PeakWidgetActions {
  const val ACTION_PLAY_PAUSE = "com.peakaudio.mobile.widget.ACTION_PLAY_PAUSE"
  const val ACTION_NEXT = "com.peakaudio.mobile.widget.ACTION_NEXT"
  const val ACTION_PREV = "com.peakaudio.mobile.widget.ACTION_PREV"
  const val ACTION_CYCLE_REPEAT = "com.peakaudio.mobile.widget.ACTION_CYCLE_REPEAT"
}

class PeakAudioPlayerWidgetProvider : AppWidgetProvider() {
  override fun onUpdate(
    context: Context,
    appWidgetManager: AppWidgetManager,
    appWidgetIds: IntArray,
  ) {
    PeakWidgetUpdater.updateWidgets(context, appWidgetManager, appWidgetIds, isMini = false)
  }
}

class PeakAudioMiniWidgetProvider : AppWidgetProvider() {
  override fun onUpdate(
    context: Context,
    appWidgetManager: AppWidgetManager,
    appWidgetIds: IntArray,
  ) {
    PeakWidgetUpdater.updateWidgets(context, appWidgetManager, appWidgetIds, isMini = true)
  }
}

object PeakWidgetUpdater {
  private const val PREFS = "peak_widget_state"

  data class WidgetSnapshot(
    val trackId: String?,
    val title: String,
    val author: String,
    val coverPath: String?,
    val isPlaying: Boolean,
    val repeatMode: String,
    val platform: String,
  )

  fun saveAndUpdateAll(
    context: Context,
    trackId: String?,
    title: String,
    author: String,
    coverPath: String?,
    isPlaying: Boolean,
    repeatMode: String,
    platform: String,
  ) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
      .putString("track_id", trackId)
      .putString("title", title)
      .putString("author", author)
      .putString("cover_path", coverPath)
      .putBoolean("is_playing", isPlaying)
      .putString("repeat_mode", repeatMode)
      .putString("platform", platform)
      .apply()
    refreshAll(context)
  }

  fun refreshAll(context: Context) {
    val mgr = AppWidgetManager.getInstance(context)
    val cardIds = mgr.getAppWidgetIds(ComponentName(context, PeakAudioPlayerWidgetProvider::class.java))
    if (cardIds.isNotEmpty()) {
      updateWidgets(context, mgr, cardIds, isMini = false)
    }
    val miniIds = mgr.getAppWidgetIds(ComponentName(context, PeakAudioMiniWidgetProvider::class.java))
    if (miniIds.isNotEmpty()) {
      updateWidgets(context, mgr, miniIds, isMini = true)
    }
  }

  private fun readSnapshot(context: Context): WidgetSnapshot {
    val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    var trackId = sp.getString("track_id", null)
    var title = sp.getString("title", null)
    var author = sp.getString("author", null)
    var coverPath = sp.getString("cover_path", null)
    val isPlaying = sp.getBoolean("is_playing", false)
    val repeatMode = sp.getString("repeat_mode", "ONE") ?: "ONE"
    var platform = sp.getString("platform", "tiktok") ?: "tiktok"

    if (title.isNullOrBlank()) {
      val dbFile = File(context.filesDir, "peak_audio_db.json")
      if (dbFile.exists()) {
        val first = runCatching { RustCoreBridge.loadState(dbFile.absolutePath).tracks.firstOrNull() }.getOrNull()
        if (first != null) {
          trackId = first.id
          title = first.title
          author = first.author
          coverPath = first.coverPath
          platform = first.platform
        }
      }
    }

    return WidgetSnapshot(
      trackId = trackId,
      title = title ?: "Peak Audio Offline",
      author = author ?: "Dotknij Play, aby odtwarzać w kółko",
      coverPath = coverPath,
      isPlaying = isPlaying,
      repeatMode = repeatMode,
      platform = platform,
    )
  }

  fun updateWidgets(
    context: Context,
    appWidgetManager: AppWidgetManager,
    appWidgetIds: IntArray,
    isMini: Boolean,
  ) {
    val snap = readSnapshot(context)
    val roundedCover = loadRoundedCoverBitmap(snap.coverPath, if (isMini) 128 else 160)

    val repeatLabel = when (snap.repeatMode) {
      "ALL" -> "W kółko: Lista"
      "OFF" -> "Powtarzanie wył."
      else -> "W kółko: 1 utwór"
    }
    val repeatIconRes = when (snap.repeatMode) {
      "ALL" -> R.drawable.ic_widget_repeat_all
      "OFF" -> R.drawable.ic_widget_repeat_off
      else -> R.drawable.ic_widget_repeat_one
    }
    val playIconRes = if (snap.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play

    val openAppIntent = Intent(context, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val openPending = PendingIntent.getActivity(
      context,
      100,
      openAppIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val playPending = serviceActionPending(context, PeakWidgetActions.ACTION_PLAY_PAUSE, 101)
    val nextPending = serviceActionPending(context, PeakWidgetActions.ACTION_NEXT, 102)
    val prevPending = serviceActionPending(context, PeakWidgetActions.ACTION_PREV, 103)
    val repeatPending = serviceActionPending(context, PeakWidgetActions.ACTION_CYCLE_REPEAT, 104)

    for (widgetId in appWidgetIds) {
      if (isMini) {
        val views = RemoteViews(context.packageName, R.layout.widget_peak_mini)
        views.setTextViewText(R.id.widget_mini_title, snap.title)
        views.setTextViewText(R.id.widget_mini_sub, "${snap.author} · $repeatLabel")
        views.setImageViewResource(R.id.widget_mini_play, playIconRes)
        views.setImageViewResource(R.id.widget_mini_repeat, repeatIconRes)
        if (roundedCover != null) {
          views.setImageViewBitmap(R.id.widget_mini_cover, roundedCover)
        } else {
          views.setImageViewResource(R.id.widget_mini_cover, R.mipmap.ic_launcher)
        }
        views.setOnClickPendingIntent(R.id.widget_mini_root, openPending)
        views.setOnClickPendingIntent(R.id.widget_mini_play, playPending)
        views.setOnClickPendingIntent(R.id.widget_mini_next, nextPending)
        views.setOnClickPendingIntent(R.id.widget_mini_repeat, repeatPending)
        appWidgetManager.updateAppWidget(widgetId, views)
      } else {
        val views = RemoteViews(context.packageName, R.layout.widget_peak_player)
        val platformText = when (snap.platform) {
          "instagram" -> "INSTAGRAM · OFFLINE"
          "youtube" -> "YT SHORTS · OFFLINE"
          "local" -> "LOKALNY · OFFLINE"
          else -> "PEAK AUDIO · OFFLINE"
        }
        views.setTextViewText(R.id.widget_badge, platformText)
        views.setTextViewText(R.id.widget_title, snap.title)
        views.setTextViewText(R.id.widget_author, snap.author)
        views.setTextViewText(R.id.widget_loop_label, repeatLabel)
        views.setImageViewResource(R.id.widget_btn_play, playIconRes)
        views.setImageViewResource(R.id.widget_btn_repeat, repeatIconRes)
        if (roundedCover != null) {
          views.setImageViewBitmap(R.id.widget_cover, roundedCover)
        } else {
          views.setImageViewResource(R.id.widget_cover, R.mipmap.ic_launcher)
        }
        views.setOnClickPendingIntent(R.id.widget_root, openPending)
        views.setOnClickPendingIntent(R.id.widget_btn_play, playPending)
        views.setOnClickPendingIntent(R.id.widget_btn_next, nextPending)
        views.setOnClickPendingIntent(R.id.widget_btn_prev, prevPending)
        views.setOnClickPendingIntent(R.id.widget_btn_repeat, repeatPending)
        appWidgetManager.updateAppWidget(widgetId, views)
      }
    }
  }

  private fun serviceActionPending(context: Context, action: String, reqCode: Int): PendingIntent {
    val intent = Intent(context, PeakAudioPlaybackService::class.java).setAction(action)
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      PendingIntent.getForegroundService(
        context,
        reqCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    } else {
      PendingIntent.getService(
        context,
        reqCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    }
  }

  private fun loadRoundedCoverBitmap(coverPath: String?, sizePx: Int): Bitmap? {
    val path = coverPath ?: return null
    val file = File(path)
    if (!file.exists()) return null
    return runCatching {
      val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      BitmapFactory.decodeFile(path, opts)
      var sample = 1
      while (opts.outWidth / sample > sizePx * 2 && opts.outHeight / sample > sizePx * 2) {
        sample *= 2
      }
      val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
      val raw = BitmapFactory.decodeFile(path, decodeOpts) ?: return null
      val scaled = Bitmap.createScaledBitmap(raw, sizePx, sizePx, true)
      if (scaled !== raw) raw.recycle()

      val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
      val canvas = Canvas(out)
      val paint = Paint(Paint.ANTI_ALIAS_FLAG)
      val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
      val radius = sizePx * 0.18f
      canvas.drawRoundRect(rect, radius, radius, paint)
      paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
      canvas.drawBitmap(scaled, 0f, 0f, paint)
      scaled.recycle()
      out
    }.getOrNull()
  }
}
