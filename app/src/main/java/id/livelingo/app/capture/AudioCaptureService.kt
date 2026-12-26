package id.livelingo.app.capture

import android.annotation.SuppressLint
import id.livelingo.app.audio.Resampler
import id.livelingo.app.audio.Segmenter
import id.livelingo.app.audio.Wav
import id.livelingo.app.ai.NineRouter
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.io.File
import android.os.SystemClock
import id.livelingo.app.audio.Block
import id.livelingo.app.audio.PcmQueue
import kotlin.math.abs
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
    private var processor: Thread? = null
    private var translator: ThreadPoolExecutor? = null
    private var router: NineRouter? = null
    private var overlay: SubtitleOverlay? = null
    private val queue = PcmQueue() // maks ~2 s
    @Volatile private var running = false
    private var startedAt = 0L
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
        if (CaptureState.ui.value.stopping) { stopSelf(); return START_NOT_STICKY }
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
        startedAt = SystemClock.elapsedRealtime()
        CaptureState.ui.update { it.copy(running = true, status = "Menangkap", samples = 0) }
        CaptureState.log("Mulai: ${Build.MODEL}, API ${Build.VERSION.SDK_INT}, rate ${rec.sampleRate}, minBuf $min")
        CaptureState.ui.update { it.copy(segments = 0, dropped = 0) }
        val prefs = getSharedPreferences("ai", MODE_PRIVATE)
        if (prefs.getBoolean("on", false)) {
            router = NineRouter(prefs.getString("key", "")!!.trim(),
                prefs.getString("model", null) ?: DEFAULT_MODEL)
            overlay = SubtitleOverlay(this)
            // 1 thread, maks 3 segmen menunggu, yang paling lama dibuang
            translator = ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
                java.util.concurrent.ArrayBlockingQueue(3), ThreadPoolExecutor.DiscardOldestPolicy())
        }
        processor = thread(name = "pcm-processor") { processLoop() }
        reader = thread(name = "pcm-reader") { readLoop(rec) }
    }

    private fun readLoop(rec: AudioRecord) {
        val buf = ShortArray(CaptureConfig.CHUNK_SAMPLES)
        var total = 0L
        var clipped = 0L
        var chunks = 0
        var silent = 0
        var errors = 0
        var sumSq = 0.0
        var secSamples = 0
        try {
            while (running) {
                val n = rec.read(buf, 0, buf.size)
                if (n < 0) {
                    if (running) { errors++; CaptureState.log("read error $n"); main.post { stopSelf() } }
                    break
                }
                if (n == 0) continue
                queue.offer(Block(buf.copyOf(n), SystemClock.elapsedRealtime()))
                total += n
                secSamples += n
                for (i in 0 until n) {
                    val v = buf[i].toInt()
                    if (abs(v) >= 32760) clipped++
                    sumSq += v.toDouble() * v
                }
                val level = AudioMeter.measure(buf, n)
                silent = if (level.peak == 0) silent + 1 else 0
                val status = if (silent >= 30) "Senyap total: sumber diam atau memblokir capture" else "Menangkap"
                CaptureState.ui.update {
                    it.copy(status = status, dbfs = level.dbfs, peak = level.peak, samples = total,
                        dropped = queue.dropped)
                }
                if (++chunks % 10 == 0) {
                    val rms = kotlin.math.sqrt(sumSq / secSamples) / 32768
                    val avg = if (rms > 0) 20 * kotlin.math.log10(rms) else -120.0
                    CaptureState.log("t=${total / CaptureConfig.SAMPLE_RATE}s rms1s=${"%.1f".format(avg)} " +
                        "blok100ms=${"%.1f".format(level.dbfs)} peak=${level.peak}")
                    sumSq = 0.0; secSamples = 0
                }
            }
        } finally {
            queue.close()
            CaptureState.log("input: sampel=$total byte=${total * 2} clipped=$clipped " +
                "(${"%.4f".format(if (total > 0) 100.0 * clipped / total else 0.0)}%) readError=$errors")
        }
    }

    private fun processLoop() {
        val resampler = Resampler()
        var count = 0
        var produced = 0L
        var lastReadAt = 0L
        val segmenter = Segmenter { pcm ->
            count++
            runCatching { Wav.write(File(cacheDir, "last.wav"), pcm) }
                .onFailure { CaptureState.log("Gagal simpan WAV: ${it.message}") }
            CaptureState.ui.update { it.copy(segments = count) }
            translate(count, Wav.bytes(pcm))
            CaptureState.log("segmen #$count t=${SystemClock.elapsedRealtime() - startedAt}ms " +
                "sampel=${pcm.size} (${"%.2f".format(pcm.size / 16000.0)} s) " +
                "lag=${SystemClock.elapsedRealtime() - lastReadAt}ms antrean=${queue.size}")
        }
        while (true) {
            val block = queue.take() ?: break
            lastReadAt = block.readAtMs
            val out = resampler.process(block.pcm)
            produced += out.size
            segmenter.feed(out)
        }
        segmenter.flush()
        CaptureState.log("pipeline: sampel16k=$produced segmen=$count vadSuara=${segmenter.speechFrames} " +
            "vadLain=${segmenter.otherFrames} antreanMaks=${queue.highWater} dibuang=${queue.dropped}")
    }

    private fun translate(n: Int, wav: ByteArray) {
        val api = router ?: return
        val output = overlay
        translator?.execute {
            runCatching {
                val t0 = SystemClock.elapsedRealtime()
                val source = api.transcribe(wav).replace(Regex("<[^>]*>"), "").trim()
                val t1 = SystemClock.elapsedRealtime()
                CaptureState.log("#$n stt ${t1 - t0}ms: $source")
                if (source.isNotEmpty()) {
                    val result = api.translate(source)
                    CaptureState.log("#$n id ${SystemClock.elapsedRealtime() - t1}ms: $result")
                    CaptureState.ui.update { it.copy(subtitle = result) }
                    if (result.isNotEmpty()) output?.show(result)
                }
            }.onFailure { CaptureState.log("#$n AI gagal: ${it.javaClass.simpleName}: ${it.message}") }
        }
    }

    override fun onDestroy() {
        running = false
        val rec = record
        val mp = projection
        val r = reader
        val p = processor
        val ai = translator
        overlay?.remove()
        overlay = null
        record = null; projection = null
        CaptureState.ui.update { it.copy(stopping = true, status = "Menghentikan") }
        mp?.unregisterCallback(callback)
        // Tanpa join di main thread
        thread(name = "pcm-cleanup") {
            val begin = SystemClock.elapsedRealtime()
            runCatching { rec?.stop() } // membangunkan read()
            r?.join()
            p?.join()
            ai?.shutdown() // selesaikan yang sudah antre
            rec?.release()
            mp?.stop()
            CaptureState.log("cleanup ${SystemClock.elapsedRealtime() - begin}ms, " +
                "reader hidup=${r?.isAlive == true} processor hidup=${p?.isAlive == true}")
            CaptureState.ui.update {
                it.copy(running = false, stopping = false, status = "Berhenti", dbfs = -120.0, peak = 0)
            }
        }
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
        const val DEFAULT_MODEL = "gemini/gemini-3.5-flash-lite"
        private const val ACTION_STOP = "stop"
        private const val EXTRA_CODE = "code"
        private const val EXTRA_DATA = "data"
        fun intent(c: Context, code: Int, data: Intent) =
            Intent(c, AudioCaptureService::class.java).putExtra(EXTRA_CODE, code).putExtra(EXTRA_DATA, data)
    }
}
