package id.livelingo.app.capture

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

data class Level(val dbfs: Double, val peak: Int)

object AudioMeter {
    fun measure(buf: ShortArray, n: Int): Level {
        var sum = 0.0
        var peak = 0
        for (i in 0 until n) {
            val s = buf[i].toInt()
            sum += s.toDouble() * s
            peak = maxOf(peak, abs(s))
        }
        val rms = sqrt(sum / n)
        val db = if (rms > 0) 20 * log10(rms / 32768.0) else -120.0
        return Level(db, peak)
    }
}
