package id.livelingo.app.capture

import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.*
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import kotlinx.coroutines.flow.update
import kotlin.concurrent.thread

class AudioCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var record: AudioRecord? = null
    private var reader: Thread? = null
    @Volatile private var running = false
    private val main = Handler(Looper.getMainLooper())

    private val callback = object : MediaProjection.Callback() {
        override fun onStop() {
            CaptureState.log("MediaProjection dihentikan")
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        if (running) return START_NOT_STICKY
        val data = if (Build.VERSION.SDK_INT >= 33)
            intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        else @Suppress("DEPRECATION") intent?.getParcelableExtra(EXTRA_DATA)
        if (data == null) { stopSelf(); return START_NOT_STICKY }
        try {
            // Foreground harus aktif sebelum getMediaProjection
            startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            start(intent!!.getIntExtra(EXTRA_CODE, 0), data)
        } catch (e: Exception) {
            CaptureState.log("GAGAL: ${e.javaClass.simpleName}: ${e.message}")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission") // diminta di MainActivity
    private fun start(code: Int, data: Intent) {
        val mgr = getSystemService(MediaProjectionManager::class.java)
        val mp = checkNotNull(mgr.getMediaProjection(code, data)) { "MediaProjection null" }
        projection = mp
        mp.registerCallback(callback, main)

        val capture = AudioPlaybackCaptureConfiguration.Builder(mp)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(CaptureConfig.SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        val min = AudioRecord.getMinBufferSize(
            CaptureConfig.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(min > 0) { "getMinBufferSize=$min" }
        val rec = AudioRecord.Builder()
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(min, CaptureConfig.CHUNK_SAMPLES * 4))
            .setAudioPlaybackCaptureConfig(capture)
            .build()
        record = rec
        check(rec.state == AudioRecord.STATE_INITIALIZED) { "AudioRecord tidak terinisialisasi" }
        rec.startRecording()
        check(rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Gagal mulai merekam" }

        running = true
        CaptureState.ui.update { it.copy(running = true, status = "Menangkap", samples = 0) }
        CaptureState.log("Mulai: ${Build.MODEL}, API ${Build.VERSION.SDK_INT}, rate ${rec.sampleRate}, minBuf $min")
        reader = thread(name = "pcm-reader") { readLoop(rec) }
    }

    private fun readLoop(rec: AudioRecord) {
        val buf = ShortArray(CaptureConfig.CHUNK_SAMPLES)
        var total = 0L
        var chunks = 0
        var silent = 0
        while (running) {
            val n = rec.read(buf, 0, buf.size)
            if (n < 0) {
                CaptureState.log("read error $n")
                main.post { stopSelf() }
                return
            }
            if (n == 0) continue
            total += n
            val level = AudioMeter.measure(buf, n)
            silent = if (level.peak == 0) silent + 1 else 0
            val status = if (silent >= 30) "Senyap total: sumber diam atau memblokir capture" else "Menangkap"
            CaptureState.ui.update {
                it.copy(status = status, dbfs = level.dbfs, peak = level.peak, samples = total)
            }
            if (++chunks % 10 == 0) CaptureState.log(
                "t=${total / CaptureConfig.SAMPLE_RATE}s dBFS=${"%.1f".format(level.dbfs)} peak=${level.peak}")
        }
    }

    override fun onDestroy() {
        running = false
        runCatching { record?.stop() } // membuka blokir read()
        reader?.join(1000)
        record?.release()
        projection?.unregisterCallback(callback)
        projection?.stop()
        record = null; projection = null; reader = null
        CaptureState.ui.update { it.copy(running = false, status = "Berhenti", dbfs = -120.0, peak = 0) }
        CaptureState.log("Semua resource dilepas")
        super.onDestroy()
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("capture", "Audio capture", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 0, Intent(this, javaClass).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "capture")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("LiveLingo menangkap audio")
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    companion object {
        private const val ACTION_STOP = "stop"
        private const val EXTRA_CODE = "code"
        private const val EXTRA_DATA = "data"
        fun intent(c: Context, code: Int, data: Intent) =
            Intent(c, AudioCaptureService::class.java).putExtra(EXTRA_CODE, code).putExtra(EXTRA_DATA, data)
    }
}
