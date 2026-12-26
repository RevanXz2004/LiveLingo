package id.livelingo.app.audio

import id.livelingo.app.capture.AudioMeter

/** VAD berbasis energi + pemotong segmen. Frame 30 ms pada 16 kHz. */
class Segmenter(private val maxFrames: Int = 200, private val onSegment: (ShortArray) -> Unit) {
    private class Frame(val index: Long, val pcm: ShortArray, val db: Double, val speech: Boolean)

    private val buffer = ShortArray(480)
    private var fill = 0
    private var floor = -60.0
    private val preroll = ArrayDeque<Frame>()
    private val current = ArrayList<Frame>()
    private var quiet = 0
    private var carried = false // current berisi sisa potongan paksa
    var speechFrames = 0L; private set
    var otherFrames = 0L; private set
    // Info segmen terakhir; posisi dalam sampel 16 kHz sejak awal sesi
    var speechStart = 0L; private set
    var speechEnd = 0L; private set
    var reason = ""; private set

    fun feed(samples: ShortArray) {
        for (s in samples) {
            buffer[fill++] = s
            if (fill == buffer.size) { handle(buffer.copyOf()); fill = 0 }
        }
    }

    private fun handle(pcm: ShortArray) {
        val db = AudioMeter.measure(pcm, pcm.size).dbfs
        floor = if (db < floor) maxOf(db, -70.0) else floor + 0.02
        val speech = db > floor + 10 && db > -50
        if (speech) speechFrames++ else otherFrames++
        val frame = Frame(speechFrames + otherFrames - 1, pcm, db, speech)
        if (current.isEmpty()) {
            preroll.addLast(frame)
            if (preroll.size > 7) preroll.removeFirst()
            if (speech) { current.addAll(preroll); preroll.clear(); quiet = 0 }
            return
        }
        current.add(frame)
        if (speech) quiet = 0 else quiet++
        // Setelah 2,5 s cukup jeda 0,36 s; sebelumnya 0,5 s
        if (quiet >= (if (current.size >= 83) 12 else 17)) flush("jeda")
        else if (current.size >= maxFrames) split()
    }

    /** Potong di frame paling pelan dalam 1 s terakhir; sisanya masuk segmen berikut. */
    private fun split() {
        var cut = current.size - 34
        for (i in cut until current.size) if (current[i].db <= current[cut].db) cut = i
        val head = current.subList(0, cut + 1)
        emit(head, "maks")
        head.clear()
        carried = current.isNotEmpty()
    }

    private fun emit(frames: List<Frame>, why: String) {
        reason = why
        speechStart = (frames.firstOrNull { it.speech } ?: frames.first()).index * 480
        speechEnd = ((frames.lastOrNull { it.speech } ?: frames.last()).index + 1) * 480
        val out = ShortArray(frames.size * 480)
        frames.forEachIndexed { i, f -> f.pcm.copyInto(out, i * 480) }
        onSegment(out)
    }

    fun flush(why: String = "akhir") {
        val voiced = current.count { it.speech }
        if (voiced >= 10 || (carried && voiced > 0)) emit(current, why)
        current.clear(); quiet = 0; carried = false
    }
}
