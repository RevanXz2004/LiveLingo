package id.livelingo.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.media.MediaPlayer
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import id.livelingo.app.capture.AudioCaptureService
import id.livelingo.app.capture.CaptureState
import id.livelingo.app.capture.Metrics
import java.io.File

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

    private var player: MediaPlayer? = null

    private fun playLast() {
        val f = File(cacheDir, "last.wav")
        if (!f.exists()) return CaptureState.log("Belum ada segmen")
        player?.release()
        player = MediaPlayer().apply { setDataSource(f.path); prepare(); start() }
    }

    override fun onDestroy() {
        player?.release()
        super.onDestroy()
    }

    private fun begin() {
        val list = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) list += Manifest.permission.POST_NOTIFICATIONS
        permissions.launch(list.toTypedArray())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("ai", MODE_PRIVATE)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    val s by CaptureState.ui.collectAsState()
                    Column(
                        Modifier.safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("LiveLingo · Phase 2", style = MaterialTheme.typography.headlineSmall)
                        Text(s.status)
                        Text("%.1f dBFS · peak %d · %d sampel".format(s.dbfs, s.peak, s.samples))
                        Text("Segmen: ${s.segments} · blok dibuang: ${s.dropped}")
                        LinearProgressIndicator(
                            progress = { ((s.dbfs + 90) / 90).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        var on by remember { mutableStateOf(prefs.getBoolean("on", false)) }
                        var key by remember { mutableStateOf(prefs.getString("gkey", "")!!) }
                        var model by remember {
                            mutableStateOf(prefs.getString("gmodel", null) ?: AudioCaptureService.DEFAULT_MODEL)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Switch(checked = on, enabled = !s.running, onCheckedChange = {
                                on = it; prefs.edit().putBoolean("on", it).apply()
                            })
                            Text("Terjemahkan lewat Gemini")
                        }
                        var maxSec by remember { mutableStateOf(prefs.getInt("maxSec", 5)) }
                        Text("Batas potongan")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (v in listOf(4, 5, 6)) {
                                val pick = { maxSec = v; prefs.edit().putInt("maxSec", v).apply() }
                                if (v == maxSec) Button(pick, enabled = !s.running) { Text("$v s") }
                                else OutlinedButton(pick, enabled = !s.running) { Text("$v s") }
                            }
                        }
                        OutlinedButton(onClick = {
                            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:$packageName")))
                        }) { Text("Izin subtitle mengambang") }
                        OutlinedTextField(key, { key = it; prefs.edit().putString("gkey", it).apply() },
                            label = { Text("API key Gemini (AI Studio)") }, singleLine = true, enabled = !s.running,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(model, { model = it; prefs.edit().putString("gmodel", it).apply() },
                            label = { Text("Model") }, singleLine = true, enabled = !s.running,
                            modifier = Modifier.fillMaxWidth())
                        Text(s.subtitle, style = MaterialTheme.typography.titleLarge)
                        Button(enabled = !s.stopping, onClick = {
                            if (s.running) stopService(Intent(this@MainActivity, AudioCaptureService::class.java))
                            else begin()
                        }) { Text(if (s.running) "Stop" else "Start Audio Capture") }
                        OutlinedButton(onClick = { playLast() }, enabled = !s.running) {
                            Text("Putar segmen terakhir")
                        }
                        OutlinedButton(onClick = {
                            getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText("log", s.log.joinToString("\n")))
                        }) { Text("Salin log") }
                        OutlinedButton(onClick = {
                            getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText("csv", Metrics.export()))
                        }) { Text("Salin CSV latensi") }
                        Text(s.log.takeLast(20).joinToString("\n"), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
