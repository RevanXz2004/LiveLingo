package id.livelingo.app.capture

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ViewTreeObserver
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView

/** Subtitle mengambang, bisa digeser naik-turun. Buat dan remove() dari main thread. */
class SubtitleOverlay(context: Context) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var view: TextView? = null
    private val hide = Runnable { view?.visibility = View.GONE }
    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.BOTTOM; y = 250 }

    init {
        if (Settings.canDrawOverlays(context)) {
            val tv = TextView(context).apply {
                setTextColor(Color.WHITE)
                setBackgroundColor(0xB0000000.toInt())
                textSize = 17f
                maxLines = 4
                gravity = Gravity.CENTER
                setPadding(24, 12, 24, 12)
                visibility = View.GONE
            }
            var startY = 0f
            var originY = 0
            tv.setOnTouchListener { v, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { startY = e.rawY; originY = params.y }
                    MotionEvent.ACTION_MOVE -> {
                        params.y = (originY + (startY - e.rawY)).toInt().coerceAtLeast(0)
                        wm.updateViewLayout(v, params)
                    }
                }
                true
            }
            wm.addView(tv, params)
            view = tv
        } else CaptureState.log("Izin tampil di atas aplikasi belum diberikan")
    }

    /** onDrawn: elapsedRealtime saat frame akan digambar, atau null bila tidak tampil. */
    fun show(text: String, onDrawn: (Long?) -> Unit) {
        main.post {
            val v = view ?: return@post onDrawn(null)
            var done = false
            fun report(at: Long?) { if (!done) { done = true; onDrawn(at) } }
            v.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    v.viewTreeObserver.removeOnPreDrawListener(this)
                    report(SystemClock.elapsedRealtime())
                    return true
                }
            })
            main.postDelayed({ report(null) }, 2_000)
            v.text = text
            v.visibility = View.VISIBLE
            main.removeCallbacks(hide)
            main.postDelayed(hide, 8_000)
        }
    }

    fun remove() {
        main.removeCallbacks(hide)
        view?.let { wm.removeView(it) }
        view = null
    }
}
