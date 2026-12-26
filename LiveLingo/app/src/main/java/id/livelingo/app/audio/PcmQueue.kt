package id.livelingo.app.audio

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

class Block(val pcm: ShortArray, val readAtMs: Long)

/** Antrean bounded, satu producer satu consumer. close() dipanggil producer setelah offer terakhir. */
class PcmQueue(capacity: Int = 20) {
    private val q = ArrayBlockingQueue<Block>(capacity)
    @Volatile private var closed = false
    @Volatile var dropped = 0; private set
    @Volatile var highWater = 0; private set
    val size get() = q.size

    fun offer(b: Block) {
        if (!q.offer(b)) {
            if (q.poll() != null) dropped++
            q.offer(b)
        }
        highWater = maxOf(highWater, q.size)
    }

    fun close() { closed = true }

    /** null hanya jika producer selesai DAN antrean habis. */
    fun take(): Block? {
        while (true) {
            val done = closed // dibaca SEBELUM poll
            val b = q.poll(if (done) 0L else 100L, TimeUnit.MILLISECONDS)
            if (b != null || done) return b
        }
    }
}
