package id.livelingo.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.livelingo.app.capture.AudioCaptureService
import id.livelingo.app.capture.CaptureState

class MainActivity : ComponentActivity() {
    private val consent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val data = it.data
        if (it.resultCode == RESULT_OK && data != null)
            startForegroundService(AudioCaptureService.intent(this, it.resultCode, data))
        else CaptureState.log("Izin MediaProjection ditolak")
    }

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            consent.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
        else CaptureState.log("Izin RECORD_AUDIO ditolak")
    }

    private fun begin() {
        val list = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) list += Manifest.permission.POST_NOTIFICATIONS
        permissions.launch(list.toTypedArray())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    val s by CaptureState.ui.collectAsState()
                    Column(
                        Modifier.safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("LiveLingo · Phase 0", style = MaterialTheme.typography.headlineSmall)
                        Text(s.status)
                        Text("%.1f dBFS · peak %d · %d sampel".format(s.dbfs, s.peak, s.samples))
                        LinearProgressIndicator(
                            progress = { ((s.dbfs + 90) / 90).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(onClick = {
                            if (s.running) stopService(Intent(this@MainActivity, AudioCaptureService::class.java))
                            else begin()
                        }) { Text(if (s.running) "Stop" else "Start Audio Capture") }
                        OutlinedButton(onClick = {
                            getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText("log", s.log.joinToString("\n")))
                        }) { Text("Salin log") }
                        Text(s.log.takeLast(20).joinToString("\n"), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
