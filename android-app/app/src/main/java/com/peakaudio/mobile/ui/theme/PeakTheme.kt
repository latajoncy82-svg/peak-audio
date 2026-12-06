package com.peakaudio.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object PeakColors {
  val Obsidian = Color(0xFF070B14)
  val DeepSlate = Color(0xFF0D1526)
  val SummitGlass = Color(0xFF152038)
  val ElevatedGlass = Color(0xFF1B2947)
  val HairlineBorder = Color(0xFF223254)
  val GlassTopBorder = Color(0x3894A3B8)
  val CyanGlow = Color(0x3338BDF8)
  val AlpineCyan = Color(0xFF38BDF8)
  val SummitIndigo = Color(0xFF818CF8)
  val EmeraldOffline = Color(0xFF34D399)
  val WarmAmber = Color(0xFFFBBF24)
  val RoseDanger = Color(0xFFFB7185)
  val TextPrimary = Color(0xFFF8FAFC)
  val TextSecondary = Color(0xFF94A3B8)
  val TextMuted = Color(0xFF64748B)
}

private val PeakDarkColorScheme = darkColorScheme(
  primary = PeakColors.AlpineCyan,
  onPrimary = PeakColors.Obsidian,
  secondary = PeakColors.SummitIndigo,
  onSecondary = PeakColors.TextPrimary,
  tertiary = PeakColors.EmeraldOffline,
  background = PeakColors.Obsidian,
  onBackground = PeakColors.TextPrimary,
  surface = PeakColors.DeepSlate,
  onSurface = PeakColors.TextPrimary,
  surfaceVariant = PeakColors.SummitGlass,
  onSurfaceVariant = PeakColors.TextSecondary,
  outline = PeakColors.HairlineBorder,
  error = PeakColors.RoseDanger,
)

@Composable
fun PeakAudioTheme(content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme = PeakDarkColorScheme,
    content = content,
  )
}
