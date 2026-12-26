package id.livelingo.app.capture

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

data class CaptureUi(
    val running: Boolean = false,
    val stopping: Boolean = false,
    val status: String = "Siap",
    val dbfs: Double = -120.0,
    val peak: Int = 0,
    val samples: Long = 0,
    val segments: Int = 0,
    val dropped: Int = 0,
    val subtitle: String = "",
    val log: List<String> = emptyList()
)

object CaptureState {
    val ui = MutableStateFlow(CaptureUi())

    fun log(msg: String) {
        Log.i(CaptureConfig.TAG, msg)
        ui.update { it.copy(log = (it.log + msg).takeLast(2000)) }
    }
}
