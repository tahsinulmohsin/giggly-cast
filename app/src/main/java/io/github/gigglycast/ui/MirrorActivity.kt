package io.github.gigglycast.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.gigglycast.media.MirrorDisplay
import io.github.gigglycast.service.ReceiverState
import io.github.gigglycast.service.ReceiverStatus
import kotlinx.coroutines.launch

/**
 * The full-screen picture while an Apple device mirrors. Nothing but a SurfaceView on black:
 * the hardware decoder renders straight into it, with no Compose layer or extra copies.
 *
 * Opens automatically when mirroring starts (ReceiverService) and finishes itself when the
 * session ends. Back leaves the picture; the session keeps running (audio continues), and
 * the iPhone's Stop Mirroring ends it.
 */
class MirrorActivity : ComponentActivity(), SurfaceHolder.Callback {

    private lateinit var frame: AspectFrame
    private lateinit var surfaceView: SurfaceView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Ask the TV for its low-latency ("game") mode over HDMI (ALLM). TV picture processing
        // otherwise adds tens to over a hundred ms on top of everything we do.
        window.setPreferMinimalPostProcessing(true)
        Log.i(TAG, "TV minimal post-processing (ALLM) supported: ${display?.isMinimalPostProcessingSupported}")

        surfaceView = SurfaceView(this).apply { holder.addCallback(this@MirrorActivity) }
        frame = AspectFrame(this).apply { addView(surfaceView) }
        setContentView(
            FrameLayout(this).apply {
                setBackgroundColor(Color.BLACK)
                addView(frame, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER))
            },
        )
        hideSystemBars()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    MirrorDisplay.videoSize.collect { size -> size?.let { (w, h) -> frame.setAspect(w, h) } }
                }
                launch {
                    ReceiverState.status.collect { s ->
                        if (s !is ReceiverStatus.Mirroring) {
                            Log.i(TAG, "Mirroring ended ($s): closing")
                            finish()
                        }
                    }
                }
            }
        }
    }

    private fun hideSystemBars() {
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        // Ask the display for a 60 Hz-compatible mode so 60 fps mirroring isn't judder-converted.
        runCatching { holder.surface.setFrameRate(60f, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE) }
        MirrorDisplay.attachSurface(holder.surface)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        // Must release the decoder's hold on the surface before this returns.
        MirrorDisplay.detachSurface()
    }

    override fun onDestroy() {
        surfaceView.holder.removeCallback(this)
        super.onDestroy()
    }

    /** Centers its child at a fixed aspect ratio inside the screen (letter/pillar-box on black). */
    private class AspectFrame(context: Context) : FrameLayout(context) {
        private var aspect = 16f / 9f

        fun setAspect(w: Int, h: Int) {
            val a = w.toFloat() / h
            if (a != aspect) {
                aspect = a
                requestLayout()
            }
        }

        @SuppressLint("DrawAllocation")
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val maxW = MeasureSpec.getSize(widthMeasureSpec)
            val maxH = MeasureSpec.getSize(heightMeasureSpec)
            var w = maxW
            var h = (maxW / aspect).toInt()
            if (h > maxH) {
                h = maxH
                w = (maxH * aspect).toInt()
            }
            val ws = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY)
            val hs = MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
            super.onMeasure(ws, hs)
            setMeasuredDimension(w, h)
        }

        init {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }

    companion object {
        private const val TAG = "MirrorActivity"

        /** Brings the mirror screen up. From the background this needs "Display over other apps". */
        fun launch(context: Context): Boolean = runCatching {
            context.startActivity(
                Intent(context, MirrorActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION,
                ),
            )
            true
        }.getOrElse {
            Log.w(TAG, "Could not open the mirror screen", it)
            false
        }
    }
}
