package id.livelingo.app.audio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

object Wav {
    fun write(file: File, pcm: ShortArray) = file.writeBytes(bytes(pcm))

    fun bytes(pcm: ShortArray, rate: Int = 16_000): ByteArray {
        val b = ByteBuffer.allocate(44 + pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + pcm.size * 2).put("WAVEfmt ".toByteArray())
        b.putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(pcm.size * 2)
        pcm.forEach { b.putShort(it) }
        return b.array()
    }
}
