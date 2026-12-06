package com.peakaudio.mobile

import com.peakaudio.mobile.model.AppSettings
import com.peakaudio.mobile.model.DownloadMode
import com.peakaudio.mobile.model.PlayerVisualMode
import com.peakaudio.mobile.model.RepeatUiMode
import com.peakaudio.mobile.ui.components.formatBytes
import com.peakaudio.mobile.ui.components.formatDuration
import com.peakaudio.mobile.update.AppUpdater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PeakAudioUnitTest {
  @Test
  fun formattingAndDefaultsMatchSpec() {
    assertEquals("0:24", formatDuration(24_000L))
    assertEquals("1:05", formatDuration(65_000L))
    assertEquals("512 KB", formatBytes(512 * 1024L))
    assertEquals("2.0 MB", formatBytes(2 * 1024 * 1024L))

    val defaults = AppSettings()
    assertEquals(RepeatUiMode.ONE.key, defaults.defaultRepeatMode)
    assertEquals(DownloadMode.MUSIC.key, defaults.defaultDownloadMode)
    assertEquals(1.0f, defaults.playbackSpeed)
    assertTrue(defaults.saveEditVideo)
    assertTrue(defaults.autoCheckUpdates)
    assertEquals(PlayerVisualMode.FULL_EDIT.key, defaults.playerVisualMode)

    assertTrue(AppUpdater.compareSemVer("v1.2.0", "1.1.0") > 0)
    assertTrue(AppUpdater.compareSemVer("v1.10.0", "1.2.0") > 0)
    assertEquals(0, AppUpdater.compareSemVer("v1.2.0", "1.2.0"))
  }
}
