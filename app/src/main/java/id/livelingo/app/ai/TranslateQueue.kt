package id.livelingo.app.ai

import android.os.SystemClock
import id.livelingo.app.capture.CaptureState
import id.livelingo.app.capture.Metrics
import id.livelingo.app.capture.Row
import id.livelingo.app.capture.SubtitleOverlay
import kotlinx.coroutines.flow.update
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Satu worker, maks 3 menunggu. Yang dibuang atau dibatalkan selalu tercatat. */
class TranslateQueue(private val api: NineRouter, private val overlay: SubtitleOverlay, private val origin: Long) {
    @Volatile private var cancelled = false
    private class Job(val row: Row, val body: () -> Unit) : Runnable { override fun run() = body() }

    // STT dan MT di jalur terpisah; masing-masing 1 worker (urutan terjaga), maks 3 menunggu
    private val sttPool = pool()
    private val mtPool = pool()

    private fun pool() = ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, ArrayBlockingQueue(3)) { r, ex ->
        if (ex.isShutdown) finish((r as Job).row, "batal")
        else {
            (ex.queue.poll() as Job?)?.let {
                CaptureState.log("#${it.row.seg} DIBUANG: antrean penuh")
                finish(it.row, "dibuang")
            }
            ex.execute(r)
        }
    }

    private fun now() = SystemClock.elapsedRealtime() - origin

    private fun finish(row: Row, status: String) {
        row.status = status
        Metrics.add(row)
    }

    fun submit(row: Row, wav: ByteArray) {
        val queued = now()
        sttPool.execute(Job(row) { transcribe(row, wav, queued) })
    }

    private fun transcribe(row: Row, wav: ByteArray, queued: Long): Unit = guard(row) guard@{
        val t0 = now()
        row.queueMs = t0 - queued
        val source = api.transcribe(wav).replace(Regex("<[^>]*>"), "").trim()
        val t1 = now()
        row.sttMs = t1 - t0
        if (cancelled) return@guard finish(row, "batal")
        CaptureState.log("#${row.seg} stt ${row.sttMs}ms: $source")
        if (source.isEmpty()) return@guard finish(row, "kosong")
        val ready = now()
        mtPool.execute(Job(row) { translate(row, source, ready) })
    }

    private fun translate(row: Row, source: String, ready: Long): Unit = guard(row) guard@{
        val t1 = now()
        row.mtQueueMs = t1 - ready
        val result = api.translate(source)
        row.mtMs = now() - t1
        if (cancelled) return@guard finish(row, "batal")
        CaptureState.log("#${row.seg} id ${row.mtMs}ms: $result")
        if (result.isEmpty()) return@guard finish(row, "kosong")
        CaptureState.ui.update { it.copy(subtitle = result) }
        overlay.show(result) { at ->
                row.drawn = at?.minus(origin)
                finish(row, if (at == null) "tanpa_overlay" else "ok")
                CaptureState.log("#${row.seg} tampil; akhir ucapan->tampil ${row.drawn?.minus(row.speechEnd)}ms")
            }
    }

    private fun guard(row: Row, body: () -> Unit) {
        try {
            body()
        } catch (e: Exception) {
            if (!cancelled) CaptureState.log("#${row.seg} AI gagal: ${e.javaClass.simpleName}: ${e.message}")
            finish(row, if (cancelled) "batal" else "gagal")
        }
    }

    /** Dipanggil saat Stop: antrean dikosongkan, hasil yang sedang berjalan diabaikan. */
    fun cancel() {
        cancelled = true
        (sttPool.shutdownNow() + mtPool.shutdownNow()).forEach { finish((it as Job).row, "batal") }
    }
}
