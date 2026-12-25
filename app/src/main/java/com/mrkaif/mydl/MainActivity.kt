package com.mrkaif.mydl

import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class MainActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private val jobs = LinkedHashMap<String, JSONObject>()
    @Volatile private var ready = false
    @Volatile private var initError: String? = null
    @Volatile private var searchId: Long = 0L
    @Volatile private var infoId: Long = 0L
    @Volatile private var infoOut: String = "{\"state\":\"idle\"}"
    @Volatile private var searchOut: String = "{\"state\":\"idle\"}"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        setContentView(web)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webViewClient = WebViewClient()
        web.addJavascriptInterface(Bridge(), "Android")
        web.loadUrl("file:///android_asset/index.html")
        Thread {
            try {
                YoutubeDL.getInstance().init(application)
                FFmpeg.getInstance().init(application)
                try { YoutubeDL.getInstance().updateYoutubeDL(application) } catch (e: Exception) {}
                ready = true
            } catch (e: Exception) {
                initError = e.message ?: "init fail"
            }
        }.start()
    }

    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    inner class Bridge {
        @JavascriptInterface
        fun start(url: String, mode: String, q: String) {
            val id = System.currentTimeMillis().toString()
            synchronized(jobs) {
                jobs[id] = JSONObject().put("id", id).put("url", url).put("status", "Starting...").put("state", "queue").put("pct", 0).put("eta", -1).put("title", "").put("mode", mode).put("q", q)
            }
            Thread { download(id, url, mode, q) }.start()
        }

        @JavascriptInterface
        fun status(): String = synchronized(jobs) {
            JSONArray(jobs.values.reversed()).toString()
        }

        @JavascriptInterface
        fun files(): String {
            val arr = JSONArray()
            val colls = listOf(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            )
            for (u in colls) {
                val isAudio = u == MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                contentResolver.query(
                    u,
                    arrayOf(MediaStore.MediaColumns._ID,
                            MediaStore.MediaColumns.DISPLAY_NAME,
                            MediaStore.MediaColumns.DATE_ADDED),
                    "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                    arrayOf("%/MyDL/%"),
                    "${MediaStore.MediaColumns.DATE_ADDED} DESC"
                )?.use { c ->
                    while (c.moveToNext()) {
                        arr.put(JSONObject()
                            .put("uri", ContentUris.withAppendedId(u, c.getLong(0)).toString())
                            .put("name", c.getString(1))
                            .put("added", c.getLong(2))
                            .put("audio", isAudio))
                    }
                }
            }
            return arr.toString()
        }

        @JavascriptInterface
        fun play(uri: String, audio: Boolean) {
            val pi = Intent(this@MainActivity, PlayerActivity::class.java)
            pi.putExtra("uri", uri)
            pi.putExtra("audio", audio)
            startActivity(pi)
        }

        @JavascriptInterface
        fun playExt(uri: String, audio: Boolean) {
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(Uri.parse(uri), if (audio) "audio/*" else "video/*")
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(i, "Play with"))
        }

        @JavascriptInterface
        fun search(q: String) {
            val sid = System.currentTimeMillis()
            searchId = sid
            searchOut = "{\"state\":\"loading\"}"
            Thread { doSearch(sid, q) }.start()
        }

        @JavascriptInterface
        fun searchResult(): String = searchOut

        @JavascriptInterface
        fun info(u: String) {
            val iid = System.currentTimeMillis()
            infoId = iid
            infoOut = "{\"state\":\"loading\"}"
            Thread { doInfo(iid, u) }.start()
        }

        @JavascriptInterface
        fun infoResult(): String = infoOut

        @JavascriptInterface
        fun shareApp() {
            Thread {
                try {
                    val dir = File(cacheDir, "share")
                    dir.mkdirs()
                    val f = File(dir, "MyDL App.apk")
                    File(applicationInfo.sourceDir).copyTo(f, overwrite = true)
                    val u = androidx.core.content.FileProvider.getUriForFile(this@MainActivity, packageName + ".fileprovider", f)
                    val i = Intent(Intent.ACTION_SEND_MULTIPLE)
                    i.type = "*/*"
                    val vf = File(dir, "How to install MyDL.mp4")
                    assets.open("install_guide.mp4").use { inp -> vf.outputStream().use { out -> inp.copyTo(out) } }
                    val vu = androidx.core.content.FileProvider.getUriForFile(this@MainActivity, packageName + ".fileprovider", vf)
                    i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf<Uri>(u, vu))
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runOnUiThread {
                        try { startActivity(Intent.createChooser(i, "Share MyDL App")) } catch (e: Exception) {}
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        android.widget.Toast.makeText(this@MainActivity, "Could not prepare the file", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }.start()
        }

        @Volatile private var updOut: String = "{\"state\":\"idle\"}"

        @JavascriptInterface
        fun checkUpdate() {
            Thread {
                try {
                    val c = java.net.URL("https://api.github.com/repos/mrkaif01/MyDL/releases/latest")
                        .openConnection() as java.net.HttpURLConnection
                    c.connectTimeout = 8000
                    c.readTimeout = 8000
                    c.setRequestProperty("Accept", "application/vnd.github+json")
                    val body = c.inputStream.bufferedReader().use { it.readText() }
                    val j = JSONObject(body)
                    val tag = j.optString("tag_name")
                    val latest = tag.substringAfterLast('.').toLongOrNull() ?: 0L
                    val cur = packageManager.getPackageInfo(packageName, 0).longVersionCode
                    val link = "https://github.com/mrkaif01/MyDL/releases/latest/download/MyDL.apk"
                    updOut = JSONObject()
                        .put("state", if (latest > cur) "new" else "same")
                        .put("tag", tag)
                        .put("url", link).toString()
                } catch (e: Exception) {
                    updOut = "{\"state\":\"err\"}"
                }
            }.start()
        }

        @JavascriptInterface
        fun updateResult(): String = updOut

        @JavascriptInterface
        fun openUrl(u: String) {
            if (!u.startsWith("https://github.com/mrkaif01/MyDL/")) return
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } catch (e: Exception) {}
        }

        private fun doInfo(iid: Long, u: String) {
            var waited = 0
            while (!ready && initError == null && waited < 240) { Thread.sleep(500); waited++ }
            if (!ready) { if (iid == infoId) infoOut = "{\"state\":\"err\"}"; return }
            try {
                val req = YoutubeDLRequest(u)
                req.addOption("--dump-single-json")
                req.addOption("--no-playlist")
                req.addOption("--no-warnings")
                val out = YoutubeDL.getInstance().execute(req).out
                val root = JSONObject(out.substring(out.indexOf('{')))
                var by = nz(root, "channel")
                if (by.isEmpty()) by = nz(root, "uploader")
                val dur = if (root.isNull("duration")) 0 else root.optDouble("duration", 0.0).toInt()
                if (iid == infoId) infoOut = JSONObject()
                    .put("state", "ok")
                    .put("title", nz(root, "title"))
                    .put("by", by)
                    .put("thumb", nz(root, "thumbnail"))
                    .put("dur", dur).toString()
            } catch (ex: Exception) {
                if (iid == infoId) infoOut = "{\"state\":\"err\"}"
            }
        }

        private fun nz(e: JSONObject, k: String): String =
            if (e.isNull(k)) "" else e.optString(k)

        private fun doSearch(sid: Long, q: String) {
            var waited = 0
            while (!ready && initError == null && waited < 240) { Thread.sleep(500); waited++ }
            if (!ready) {
                if (sid == searchId) searchOut = JSONObject().put("state", "err").put("msg", initError ?: "engine not ready").toString()
                return
            }
            try {
                val req = YoutubeDLRequest("ytsearch10:$q")
                req.addOption("--flat-playlist")
                req.addOption("--dump-single-json")
                req.addOption("--no-warnings")
                val out = YoutubeDL.getInstance().execute(req).out
                val root = JSONObject(out.substring(out.indexOf('{')))
                val ents = root.optJSONArray("entries") ?: JSONArray()
                val arr = JSONArray()
                for (i in 0 until ents.length()) {
                    val e = ents.optJSONObject(i) ?: continue
                    val vid = nz(e, "id")
                    if (vid.isEmpty()) continue
                    var by = nz(e, "channel")
                    if (by.isEmpty()) by = nz(e, "uploader")
                    val dur = if (e.isNull("duration")) 0 else e.optDouble("duration", 0.0).toInt()
                    arr.put(JSONObject()
                        .put("id", vid)
                        .put("title", nz(e, "title"))
                        .put("by", by)
                        .put("dur", dur)
                        .put("url", "https://www.youtube.com/watch?v=" + vid))
                }
                if (sid == searchId) searchOut = JSONObject().put("state", "ok").put("items", arr).toString()
            } catch (ex: Exception) {
                if (sid == searchId) searchOut = JSONObject().put("state", "err").put("msg", (ex.message ?: "search failed").take(80)).toString()
            }
        }

        @JavascriptInterface
        fun cancel(id: String) {
            setJob(id, "cancel", true)
            try { YoutubeDL.getInstance().destroyProcessById(id) } catch (e: Exception) {}
        }

        @JavascriptInterface
        fun delete(uri: String) {
            try { contentResolver.delete(Uri.parse(uri), null, null) } catch (e: Exception) {}
        }
    }

    private fun setJob(id: String, k: String, v: Any) {
        synchronized(jobs) { jobs[id]?.put(k, v) }
    }

    private fun errLine(m: String?): String {
        val ls = (m ?: "").lines()
        val e = ls.lastOrNull { it.contains("ERROR:") } ?: ls.lastOrNull { it.isNotBlank() } ?: "failed"
        return e.replace("ERROR: ", "").trim().take(110)
    }

    private fun setStatus(id: String, s: String) {
        synchronized(jobs) {
            val j = jobs[id] ?: return
            j.put("status", s)
            if (s.startsWith("Done")) { j.put("state", "done"); j.put("pct", 100) }
            else if (s.startsWith("Error")) j.put("state", "err")
            else if (s.startsWith("Cancelled")) j.put("state", "cancel")
            Unit
        }
    }

    private fun download(id: String, url: String, mode: String, q: String) {
        var waited = 0
        while (!ready && initError == null && waited < 240) { Thread.sleep(500); waited++ }
        if (!ready) { setStatus(id, "Error ❌ ${initError ?: "engine ready nahi hua"}"); return }

        val tmp = File(cacheDir, "dl_$id")
        tmp.mkdirs()
        try {
            val req = YoutubeDLRequest(url)
            if (mode == "mp3") {
                req.addOption("-x")
                req.addOption("--audio-format", "mp3")
            } else {
                req.addOption("-f", if (q.toInt() > 1080) "bv*[height<=$q][vcodec^=vp09]+ba[acodec^=mp4a]/bv*[height<=$q]+ba/b[height<=$q]" else "bv*[height<=$q][vcodec^=avc1]+ba[acodec^=mp4a]/b[height<=$q][ext=mp4]/b")
                req.addOption("--merge-output-format", "mp4")
            }
            req.addOption("--no-mtime")
            req.addOption("--restrict-filenames")
            req.addOption("-o", tmp.absolutePath + "/%(title).80B.%(ext)s")

            YoutubeDL.getInstance().execute(req, id) { p, eta, line ->
                if (p >= 0) {
                    setJob(id, "pct", p.toInt())
                    setJob(id, "eta", eta)
                    setJob(id, "state", "down")
                    setStatus(id, "Downloading ${p.toInt()}%")
                }
                val d = line.indexOf("Destination: ")
                if (d >= 0) {
                    val nm = File(line.substring(d + 13).trim()).nameWithoutExtension
                        .replace(Regex("\\.f\\d+$"), "").replace('_', ' ')
                    setJob(id, "title", nm)
                }
                Unit
            }

            setStatus(id, "Saving...")
            setJob(id, "state", "proc")
            setJob(id, "pct", 100)
            tmp.listFiles()?.filter { it.extension == "mp4" || it.extension == "mp3" }
                ?.forEach { save(it) }
            setStatus(id, "Done ✅")
        } catch (e: Exception) {
            if (synchronized(jobs) { jobs[id]?.optBoolean("cancel") } == true) setStatus(id, "Cancelled") else setStatus(id, "Error ❌ ${errLine(e.message)}")
        } finally {
            tmp.deleteRecursively()
        }
    }

    private fun save(f: File) {
        val audio = f.extension == "mp3"
        val coll = if (audio)
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
            put(MediaStore.MediaColumns.MIME_TYPE, if (audio) "audio/mpeg" else "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH,
                (if (audio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES) + "/MyDL")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(coll, cv) ?: return
        contentResolver.openOutputStream(uri)?.use { out ->
            f.inputStream().use { it.copyTo(out) }
        }
        cv.clear()
        cv.put(MediaStore.MediaColumns.IS_PENDING, 0)
        contentResolver.update(uri, cv, null, null)
    }
}
