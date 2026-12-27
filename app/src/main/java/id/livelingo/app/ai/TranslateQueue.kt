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
class TranslateQueue(private val api: GeminiClient, private val overlay: SubtitleOverlay, private val origin: Long) {
    @Volatile private var cancelled = false
    private var pausedUntil = 0L // jeda setelah 429
    private class Job(val row: Row, val body: () -> Unit) : Runnable { override fun run() = body() }

    private val pool = ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, ArrayBlockingQueue(3)) { r, ex ->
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
        pool.execute(Job(row) { process(row, wav, queued) })
    }

    private fun process(row: Row, wav: ByteArray, queued: Long) {
        val t0 = now()
        row.queueMs = t0 - queued
        if (cancelled) return finish(row, "batal")
        if (t0 < pausedUntil) return finish(row, "kuota")
        try {
            val (source, result) = api.translate(wav)
            row.sttMs = now() - t0 // STT + terjemahan dalam satu request
            if (cancelled) return finish(row, "batal")
            CaptureState.log("#${row.seg} ai ${row.sttMs}ms: $source => $result")
            if (result.isEmpty()) return finish(row, "kosong")
            CaptureState.ui.update { it.copy(subtitle = result) }
            overlay.show(result) { at ->
                row.drawn = at?.minus(origin)
                finish(row, if (at == null) "tanpa_overlay" else "ok")
            }
        } catch (e: QuotaException) {
            pausedUntil = now() + 20_000
            CaptureState.log("#${row.seg} KUOTA HABIS, jeda 20 s: ${e.message}")
            finish(row, "kuota")
        } catch (e: Exception) {
            if (!cancelled) CaptureState.log("#${row.seg} AI gagal: ${e.javaClass.simpleName}: ${e.message}")
            finish(row, if (cancelled) "batal" else "gagal")
        }
    }

    /** Dipanggil saat Stop: antrean dikosongkan, hasil yang sedang berjalan diabaikan. */
    fun cancel() {
        cancelled = true
        pool.shutdownNow().forEach { finish((it as Job).row, "batal") }
    }
}
