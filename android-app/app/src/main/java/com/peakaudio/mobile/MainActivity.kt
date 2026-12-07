package com.peakaudio.mobile

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.peakaudio.mobile.ui.PeakAudioApp
import com.peakaudio.mobile.ui.PeakAudioViewModel
import com.peakaudio.mobile.ui.theme.PeakAudioTheme

class MainActivity : ComponentActivity() {
  private val viewModel: PeakAudioViewModel by viewModels()

  private val notificationPermissionLauncher = registerForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { _ -> }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    requestNotificationsIfNeeded()
    handleIncomingIntent(intent)

    setContent {
      PeakAudioTheme {
        PeakAudioApp(viewModel = viewModel)
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleIncomingIntent(intent)
  }

  private fun handleIncomingIntent(intent: Intent?) {
    if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
      val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
      if (sharedText.isNotBlank()) {
        viewModel.handleSharedText(sharedText)
      }
      return
    }
    if (intent?.action == Intent.ACTION_VIEW) {
      val data = intent.data ?: return
      if (data.scheme == "peakaudio" && data.host == "auth") {
        viewModel.handleAuthCallback(data)
      }
    }
  }

  private fun requestNotificationsIfNeeded() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted = ContextCompat.checkSelfPermission(
        this,
        Manifest.permission.POST_NOTIFICATIONS,
      ) == PackageManager.PERMISSION_GRANTED
      if (!granted) {
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
      }
    }
  }
}
