package id.livelingo.app.audio

import org.junit.Assert.*
import org.junit.Test
import kotlin.concurrent.thread
import kotlin.math.*

private fun sine(hz: Double, n: Int, rate: Int, amp: Int = 10000) =
    ShortArray(n) { (amp * sin(2 * PI * hz * it / rate)).roundToInt().toShort() }

private fun gainDb(hz: Double): Double {
    val out = Resampler().process(sine(hz, 48000, 48000)).drop(100)
    val rms = sqrt(out.sumOf { it.toDouble() * it } / out.size)
    return 20 * log10(rms / (10000 / sqrt(2.0)) + 1e-9)
}

class ResamplerTest {
    @Test fun outputCount() {
        for (n in listOf(0, 1, 2, 3, 4800, 4801)) assertEquals((n + 2) / 3, Resampler().process(ShortArray(n)).size)
    }
    @Test fun dc() {
        Resampler().process(ShortArray(4800) { 1000 }).drop(30).forEach { assertTrue(abs(it - 1000) <= 1) }
    }
    @Test fun passbandAndAlias() {
        assertEquals(0.0, gainDb(1000.0), 0.3)
        assertTrue(gainDb(6000.0) > -1.5)
        for (hz in listOf(10000.0, 12000.0, 15000.0, 20000.0)) assertTrue("$hz", gainDb(hz) < -40)
    }
    @Test fun frequencyKept() {
        val out = Resampler().process(sine(1000.0, 48000, 48000)).drop(100)
        val crossings = (1 until out.size).count { out[it - 1] < 0 && out[it] >= 0 }
        assertEquals(out.size / 16.0, crossings.toDouble(), 2.0)
    }
    @Test fun blocksMatchWhole() {
        val x = sine(1234.0, 14401, 48000, 32767)
        val r = Resampler()
        val parts = x.toList().chunked(1000).flatMap { r.process(it.toShortArray()).toList() }
        assertArrayEquals(Resampler().process(x), parts.toShortArray())
    }
}

class SegmenterTest {
    private fun run(vararg parts: ShortArray): List<Int> {
        val sizes = mutableListOf<Int>()
        val s = Segmenter { sizes += it.size }
        parts.forEach(s::feed)
        s.flush()
        return sizes
    }
    @Test fun silence() = assertTrue(run(ShortArray(48000)).isEmpty())
    @Test fun oneBurst() = assertEquals(listOf(53 * 480),
        run(ShortArray(33 * 480), sine(500.0, 30 * 480, 16000), ShortArray(30 * 480)))
    @Test fun cutsAtQuietestPoint() = assertEquals(listOf(171 * 480, 100 * 480),
        run(sine(500.0, 170 * 480, 16000), sine(500.0, 480, 16000, 100), sine(500.0, 100 * 480, 16000)))
    @Test fun speechBounds() {
        lateinit var s: Segmenter
        var got = Triple(0L, 0L, "")
        s = Segmenter { got = Triple(s.speechStart, s.speechEnd, s.reason) }
        s.feed(ShortArray(33 * 480))
        s.feed(sine(500.0, 30 * 480, 16000))
        s.feed(ShortArray(30 * 480))
        assertEquals(Triple(33 * 480L, 63 * 480L, "jeda"), got)
    }
    @Test fun shortPauseAfterSoftLimit() = assertEquals(listOf(112 * 480),
        run(sine(500.0, 100 * 480, 16000), ShortArray(30 * 480)))
    @Test fun maxLength() {
        val sizes = run(sine(500.0, 13 * 16000, 16000))
        assertEquals(3, sizes.size)
        assertTrue(sizes.all { it <= 200 * 480 && it % 480 == 0 })
    }
}

class PcmQueueTest {
    private fun block(i: Int) = Block(shortArrayOf(i.toShort()), 0)

    @Test fun drainsAfterClose() {
        val q = PcmQueue()
        repeat(5) { q.offer(block(it)) }
        q.close()
        assertEquals(5, generateSequence { q.take() }.count())
    }
    @Test fun dropsOldest() {
        val q = PcmQueue(2)
        repeat(3) { q.offer(block(it)) }
        q.close()
        assertEquals(1, q.dropped)
        assertEquals(1.toShort(), q.take()!!.pcm[0])
    }
    @Test fun lateBlockNotLost() {
        val q = PcmQueue()
        var got = 0
        val consumer = thread { while (q.take() != null) got++ }
        Thread.sleep(250) // consumer menunggu pada antrean kosong
        q.offer(block(1))
        q.close()
        consumer.join(2000)
        assertFalse(consumer.isAlive)
        assertEquals(1, got)
    }
}
