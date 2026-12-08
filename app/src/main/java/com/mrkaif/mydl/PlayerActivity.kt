package com.mrkaif.mydl

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.provider.MediaStore
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.MediaController
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class PlayerActivity : AppCompatActivity() {
    private lateinit var vv: VideoView
    private lateinit var root: FrameLayout
    private var vw = 0
    private var vh = 0
    private var fill = false
    private var zoom = 1f
    private var tx = 0f
    private var ty = 0f
    private var lx = 0f
    private var ly = 0f
    private val sd by lazy {
        ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                zoom = (zoom * d.scaleFactor).coerceIn(1f, 5f)
                applyZoom()
                return true
            }
        })
    }
    private val gd by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                zoom = if (zoom > 1f) 1f else 2.5f
                tx = 0f
                ty = 0f
                applyZoom()
                return true
            }
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val uri = Uri.parse(intent.getStringExtra("uri") ?: "")
        val audio = intent.getBooleanExtra("audio", false)

        root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        vv = VideoView(this)
        root.addView(vv, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))

        if (audio) {
            val tv = TextView(this)
            tv.text = "🎧\n" + nameOf(uri)
            tv.setTextColor(Color.WHITE)
            tv.textSize = 20f
            tv.gravity = Gravity.CENTER
            tv.setPadding(48, 48, 48, 48)
            root.addView(tv, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
        } else {
            val bar = LinearLayout(this)
            bar.orientation = LinearLayout.HORIZONTAL
            val rot = makeBtn("⛶ Rotate")
            val fit = makeBtn("Fill")
            rot.setOnClickListener { toggleOrientation() }
            fit.setOnClickListener {
                fill = !fill
                fit.text = if (fill) "Fit" else "Fill"
                applySize()
            }
            val bp = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
            bp.setMargins(0, 0, 16, 0)
            bar.addView(rot, bp)
            bar.addView(fit, bp)
            val lp = FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END)
            lp.setMargins(0, 56, 24, 0)
            root.addView(bar, lp)
        }
        setContentView(root)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        val ctl = WindowInsetsControllerCompat(window, root)
        ctl.hide(WindowInsetsCompat.Type.systemBars())
        ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applySize() }

        val mc = MediaController(this)
        vv.setMediaController(mc)
        vv.setVideoURI(uri)
        vv.setOnPreparedListener { mp ->
            vw = mp.videoWidth
            vh = mp.videoHeight
            if (!audio && vw > vh &&
                resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
            root.post { applySize() }
            mp.start()
            mc.show(3000)
        }
        vv.setOnErrorListener { _, _, _ ->
            Toast.makeText(this, "MyDL could not play this file, opening another player", Toast.LENGTH_LONG).show()
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(uri, if (audio) "audio/*" else "video/*")
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            try { startActivity(Intent.createChooser(i, "Play with")) } catch (e: Exception) {}
            finish()
            true
        }
    }

    private fun applyZoom() {
        if (!::vv.isInitialized) return
        val mx = maxOf(0f, (vv.width * zoom - root.width) / 2f)
        val my = maxOf(0f, (vv.height * zoom - root.height) / 2f)
        tx = tx.coerceIn(-mx, mx)
        ty = ty.coerceIn(-my, my)
        vv.scaleX = zoom
        vv.scaleY = zoom
        vv.translationX = tx
        vv.translationY = ty
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!::vv.isInitialized) return super.dispatchTouchEvent(ev)
        sd.onTouchEvent(ev)
        gd.onTouchEvent(ev)
        if (sd.isInProgress || ev.pointerCount > 1) {
            lx = ev.x
            ly = ev.y
            return true
        }
        if (zoom > 1f) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lx = ev.x; ly = ev.y }
                MotionEvent.ACTION_MOVE -> {
                    tx += ev.x - lx
                    ty += ev.y - ly
                    lx = ev.x
                    ly = ev.y
                    applyZoom()
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        zoom = 1f
        tx = 0f
        ty = 0f
        root.post { applyZoom() }
    }

    private fun makeBtn(t: String): TextView {
        val b = TextView(this)
        b.text = t
        b.setTextColor(Color.WHITE)
        b.textSize = 14f
        b.setPadding(28, 16, 28, 16)
        b.setBackgroundColor(0x99000000.toInt())
        return b
    }

    private fun toggleOrientation() {
        val land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        requestedOrientation = if (land)
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        else
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    private fun applySize() {
        val cw = root.width
        val ch = root.height
        if (vw <= 0 || vh <= 0 || cw <= 0 || ch <= 0) return
        val sFit = minOf(cw.toFloat() / vw, ch.toFloat() / vh)
        val sFill = maxOf(cw.toFloat() / vw, ch.toFloat() / vh)
        val s = if (fill) sFill else sFit
        vv.layoutParams = FrameLayout.LayoutParams((vw * s).toInt(), (vh * s).toInt(), Gravity.CENTER)
    }

    private fun nameOf(u: Uri): String {
        try {
            contentResolver.query(u, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) return c.getString(0).substringBeforeLast('.').replace('_', ' ')
            }
        } catch (e: Exception) {}
        return ""
    }

    override fun onPause() {
        super.onPause()
        if (::vv.isInitialized) vv.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::vv.isInitialized) vv.stopPlayback()
    }
}
