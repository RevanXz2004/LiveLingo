package id.livelingo.app.audio

import kotlin.math.*

/** 48 kHz -> 16 kHz: low-pass FIR (windowed sinc, 7 kHz) lalu ambil tiap sampel ke-3. */
class Resampler {
    private val taps = 63
    private val h = FloatArray(taps).also { h ->
        val fc = 7000.0 / 48000
        for (i in 0 until taps) {
            val m = i - (taps - 1) / 2
            val sinc = if (m == 0) 2 * fc else sin(2 * PI * fc * m) / (PI * m)
            h[i] = (sinc * (0.54 - 0.46 * cos(2 * PI * i / (taps - 1)))).toFloat()
        }
        val sum = h.sum()
        for (i in h.indices) h[i] /= sum
    }
    private val hist = FloatArray(taps)
    private var pos = 0
    private var phase = 0

    fun process(input: ShortArray): ShortArray {
        val out = ShortArray(input.size / 3 + 1)
        var n = 0
        for (s in input) {
            hist[pos] = s.toFloat()
            pos = (pos + 1) % taps
            if (phase == 0) {
                var acc = 0f
                for (i in 0 until taps) acc += h[i] * hist[(pos + i) % taps]
                out[n++] = acc.roundToInt().coerceIn(-32768, 32767).toShort()
            }
            phase = (phase + 1) % 3
        }
        return out.copyOf(n)
    }
}
