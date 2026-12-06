package com.peakaudio.mobile.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.peakaudio.mobile.ui.theme.PeakColors
import java.io.File

@Composable
fun PeakAuroraBackground(modifier: Modifier = Modifier) {
  Canvas(modifier = modifier.fillMaxSize()) {
    drawRect(color = PeakColors.Obsidian)
    drawCircle(
      brush = Brush.radialGradient(
        colors = listOf(PeakColors.AlpineCyan.copy(alpha = 0.16f), Color.Transparent),
        center = Offset(size.width * 0.18f, size.height * 0.08f),
        radius = size.width * 0.78f,
      ),
      center = Offset(size.width * 0.18f, size.height * 0.08f),
      radius = size.width * 0.78f,
    )
    drawCircle(
      brush = Brush.radialGradient(
        colors = listOf(PeakColors.SummitIndigo.copy(alpha = 0.14f), Color.Transparent),
        center = Offset(size.width * 0.88f, size.height * 0.40f),
        radius = size.width * 0.72f,
      ),
      center = Offset(size.width * 0.88f, size.height * 0.40f),
      radius = size.width * 0.72f,
    )
    drawCircle(
      brush = Brush.radialGradient(
        colors = listOf(PeakColors.EmeraldOffline.copy(alpha = 0.07f), Color.Transparent),
        center = Offset(size.width * 0.22f, size.height * 0.85f),
        radius = size.width * 0.68f,
      ),
      center = Offset(size.width * 0.22f, size.height * 0.85f),
      radius = size.width * 0.68f,
    )
  }
}

@Composable
fun PeakGlassCard(
  modifier: Modifier = Modifier,
  accentBorder: Boolean = false,
  cornerRadius: Dp = 20.dp,
  content: @Composable ColumnScope.() -> Unit,
) {
  val shape = RoundedCornerShape(cornerRadius)
  Surface(
    shape = shape,
    color = Color.Transparent,
    border = BorderStroke(
      width = 1.dp,
      color = if (accentBorder) PeakColors.AlpineCyan.copy(alpha = 0.6f) else PeakColors.HairlineBorder,
    ),
    modifier = modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier
        .background(
          Brush.verticalGradient(
            colors = listOf(
              PeakColors.ElevatedGlass.copy(alpha = 0.72f),
              PeakColors.DeepSlate.copy(alpha = 0.94f),
            ),
          ),
        ),
      content = content,
    )
  }
}

@Composable
fun TrackCoverArt(
  coverPath: String?,
  size: Dp,
  cornerRadius: Dp = 12.dp,
  accentColor: Color = PeakColors.AlpineCyan,
) {
  val shape = RoundedCornerShape(cornerRadius)
  Box(
    modifier = Modifier
      .size(size)
      .clip(shape)
      .background(
        Brush.linearGradient(
          colors = listOf(PeakColors.SummitGlass, accentColor.copy(alpha = 0.25f)),
        ),
      )
      .border(1.dp, PeakColors.HairlineBorder, shape),
    contentAlignment = Alignment.Center,
  ) {
    val file = coverPath?.let(::File)?.takeIf { it.exists() }
    if (file != null) {
      AsyncImage(
        model = file,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize(),
      )
    } else {
      Icon(
        imageVector = Icons.Rounded.GraphicEq,
        contentDescription = null,
        tint = accentColor,
        modifier = Modifier.size(size * 0.48f),
      )
    }
  }
}

@Composable
fun AnimatedEqualizerIcon(
  isPlaying: Boolean,
  modifier: Modifier = Modifier,
) {
  val transition = rememberInfiniteTransition(label = "eq")
  val h1 by transition.animateFloat(
    initialValue = 0.25f,
    targetValue = 0.95f,
    animationSpec = infiniteRepeatable(tween(420), RepeatMode.Reverse),
    label = "bar1",
  )
  val h2 by transition.animateFloat(
    initialValue = 0.9f,
    targetValue = 0.3f,
    animationSpec = infiniteRepeatable(tween(340), RepeatMode.Reverse),
    label = "bar2",
  )
  val h3 by transition.animateFloat(
    initialValue = 0.4f,
    targetValue = 1.0f,
    animationSpec = infiniteRepeatable(tween(480), RepeatMode.Reverse),
    label = "bar3",
  )
  val bars = if (isPlaying) listOf(h1, h2, h3) else listOf(0.4f, 0.7f, 0.4f)
  Row(
    modifier = modifier.height(14.dp),
    horizontalArrangement = Arrangement.spacedBy(2.dp),
    verticalAlignment = Alignment.Bottom,
  ) {
    bars.forEach { frac ->
      Box(
        modifier = Modifier
          .width(3.dp)
          .height((14f * frac).dp)
          .clip(RoundedCornerShape(2.dp))
          .background(PeakColors.AlpineCyan),
      )
    }
  }
}

@Composable
fun PlatformBadge(platform: String, fullLabel: Boolean = false) {
  val (shortLabel, longLabel, colors) = when (platform) {
    "instagram" -> Triple("IG", "Instagram", Color(0x28F472B6) to Color(0xFFF472B6))
    "youtube" -> Triple("YT", "YT Shorts", Color(0x28FB7185) to Color(0xFFFB7185))
    "local" -> Triple("PLIK", "Lokalne", Color(0x2834D399) to Color(0xFF34D399))
    else -> Triple("TT", "TikTok", Color(0x2838BDF8) to Color(0xFF38BDF8))
  }
  val (bg, fg) = colors
  Box(
    modifier = Modifier
      .clip(RoundedCornerShape(6.dp))
      .background(bg)
      .padding(horizontal = if (fullLabel) 7.dp else 5.dp, vertical = 2.dp),
  ) {
    Text(
      text = if (fullLabel) longLabel else shortLabel,
      color = fg,
      fontSize = if (fullLabel) 10.sp else 9.sp,
      fontWeight = FontWeight.ExtraBold,
    )
  }
}

@Composable
fun WaveformSeekBar(
  peaks: List<Float>,
  progressFraction: Float,
  onSeekFraction: (Float) -> Unit,
  modifier: Modifier = Modifier,
) {
  val bars = if (peaks.isEmpty()) List(48) { 0.35f } else peaks
  val clamped = progressFraction.coerceIn(0f, 1f)
  val activeBrush = Brush.verticalGradient(
    colors = listOf(PeakColors.AlpineCyan, PeakColors.SummitIndigo),
  )

  Canvas(
    modifier = modifier
      .fillMaxWidth()
      .height(58.dp)
      .pointerInput(bars.size) {
        detectTapGestures { offset ->
          val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
          onSeekFraction(frac)
        }
      }
      .pointerInput(bars.size) {
        detectHorizontalDragGestures { change, _ ->
          change.consume()
          val frac = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
          onSeekFraction(frac)
        }
      },
  ) {
    val count = bars.size
    val gap = 3.dp.toPx()
    val totalGap = gap * (count - 1).coerceAtLeast(0)
    val barWidth = ((size.width - totalGap) / count).coerceAtLeast(2f)
    val midY = size.height / 2f

    bars.forEachIndexed { idx, amp ->
      val frac = idx.toFloat() / count.toFloat()
      val active = frac <= clamped
      val barH = (amp.coerceIn(0.14f, 1f) * size.height * 0.84f).coerceAtLeast(6f)
      val left = idx * (barWidth + gap)
      val top = midY - barH / 2f
      if (active) {
        drawRoundRect(
          brush = activeBrush,
          topLeft = Offset(left, top),
          size = Size(barWidth, barH),
          cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
        )
      } else {
        drawRoundRect(
          color = PeakColors.HairlineBorder,
          topLeft = Offset(left, top),
          size = Size(barWidth, barH),
          cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
        )
      }
    }

    val headX = (clamped * size.width).coerceIn(6.dp.toPx(), size.width - 6.dp.toPx())
    drawCircle(
      color = PeakColors.AlpineCyan.copy(alpha = 0.28f),
      radius = 8.dp.toPx(),
      center = Offset(headX, midY),
    )
    drawCircle(
      color = PeakColors.TextPrimary,
      radius = 4.dp.toPx(),
      center = Offset(headX, midY),
    )
  }
}

fun formatDuration(ms: Long): String {
  if (ms <= 0L) return "0:00"
  val totalSec = ms / 1000L
  val mins = totalSec / 60L
  val secs = totalSec % 60L
  return "%d:%02d".format(mins, secs)
}

fun formatBytes(bytes: Long): String {
  if (bytes <= 0L) return "0 KB"
  val kb = bytes / 1024.0
  return if (kb < 1024.0) {
    java.lang.String.format(java.util.Locale.US, "%.0f KB", kb)
  } else {
    java.lang.String.format(java.util.Locale.US, "%.1f MB", kb / 1024.0)
  }
}

fun parseHexColor(hex: String, fallback: Color = PeakColors.AlpineCyan): Color {
  return runCatching {
    Color(android.graphics.Color.parseColor(hex))
  }.getOrElse { fallback }
}
