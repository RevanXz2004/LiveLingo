package id.livelingo.app.audio

import id.livelingo.app.capture.AudioMeter

/** VAD berbasis energi + pemotong segmen. Frame 30 ms pada 16 kHz. */
class Segmenter(private val onSegment: (ShortArray) -> Unit) {
    private val frame = ShortArray(480)
    private var fill = 0
    private var floor = -60.0
    private val preroll = ArrayDeque<ShortArray>()
    private val current = ArrayList<ShortArray>()
    private var voiced = 0
    private var quiet = 0
    var speechFrames = 0L; private set
    var otherFrames = 0L; private set

    fun feed(samples: ShortArray) {
        for (s in samples) {
            frame[fill++] = s
            if (fill == frame.size) { handle(frame.copyOf()); fill = 0 }
        }
    }

    private fun handle(f: ShortArray) {
        val db = AudioMeter.measure(f, f.size).dbfs
        floor = if (db < floor) maxOf(db, -70.0) else floor + 0.02
        val speech = db > floor + 10 && db > -50
        if (speech) speechFrames++ else otherFrames++
        if (current.isEmpty()) {
            preroll.addLast(f)
            if (preroll.size > 7) preroll.removeFirst()
            if (speech) { current.addAll(preroll); preroll.clear(); voiced = 1; quiet = 0 }
            return
        }
        current.add(f)
        if (speech) { voiced++; quiet = 0 } else quiet++
        if (quiet >= 17 || current.size >= 200) flush() // jeda ~0,5 s atau maks 6 s
    }

    fun flush() {
        if (voiced >= 10) {
            val out = ShortArray(current.size * 480)
            current.forEachIndexed { i, f -> f.copyInto(out, i * 480) }
            onSegment(out)
        }
        current.clear(); voiced = 0; quiet = 0
    }
}
