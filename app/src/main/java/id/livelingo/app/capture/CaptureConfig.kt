package id.livelingo.app.capture

object CaptureConfig {
    const val TAG = "LiveLingoCapture"
    const val SAMPLE_RATE = 48_000
    const val CHUNK_SAMPLES = SAMPLE_RATE / 10 // 100 ms mono
}
