package com.mrkaif.mydl

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val uri = Uri.parse(intent.getStringExtra("uri") ?: "")
        val audio = intent.getBooleanExtra("audio", false)

        val root = FrameLayout(this)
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
        }
        setContentView(root)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        val ctl = WindowInsetsControllerCompat(window, root)
        ctl.hide(WindowInsetsCompat.Type.systemBars())
        ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

        val mc = MediaController(this)
        mc.setAnchorView(vv)
        vv.setMediaController(mc)
        vv.setVideoURI(uri)
        vv.setOnPreparedListener { mp ->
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
