package md.scorpan.mycinema

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : Activity() {

    companion object {
        const val SERVER = "http://192.168.0.171:8099"
        const val REPO = "mscorpan/MyCinema"
    }

    private lateinit var web: WebView
    private var fullView: View? = null
    private var fullCallback: WebChromeClient.CustomViewCallback? = null
    private lateinit var chrome: WebChromeClient

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        web = WebView(this)
        setContentView(web)
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = false
        }
        web.addJavascriptInterface(Bridge(), "AndroidBridge")
        web.webViewClient = object : WebViewClient() {
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    view.loadData(
                        "<html><body style='background:#141414;color:#ddd;font-family:sans-serif;padding:40px;font-size:22px'>" +
                            "NAS-ul nu răspunde (192.168.0.171). Verifică dacă telefonul e pe Wi-Fi-ul de acasă și dacă NAS-ul e pornit.<br><br>" +
                            "<a style='color:#f5c518' href='$SERVER/'>Reîncearcă</a></body></html>",
                        "text/html; charset=utf-8", "utf-8"
                    )
                }
            }
        }
        chrome = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                fullView = view
                fullCallback = callback
                (window.decorView as FrameLayout).addView(view, FrameLayout.LayoutParams(-1, -1))
                web.visibility = View.GONE
            }

            override fun onHideCustomView() {
                fullView?.let { (window.decorView as FrameLayout).removeView(it) }
                fullView = null
                web.visibility = View.VISIBLE
                fullCallback?.onCustomViewHidden()
            }
        }
        web.webChromeClient = chrome
        web.loadUrl("$SERVER/")
        if (savedInstanceState == null) handleShare(intent)
        checkUpdate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    private fun handleShare(intent: Intent?) {
        if (intent == null) return
        val text = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        } ?: return
        val link = Regex("magnet:\\?[^\\s]+").find(text)?.value ?: text.trim()
        if (!link.startsWith("magnet:") && !link.startsWith("http")) return
        Thread {
            val ok = try {
                val c = URL("$SERVER/api/links").openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.doOutput = true
                c.connectTimeout = 8000
                c.readTimeout = 15000
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(JSONObject().put("link", link).toString().toByteArray()) }
                val code = c.responseCode
                c.disconnect()
                code in 200..299
            } catch (e: Exception) {
                false
            }
            runOnUiThread {
                Toast.makeText(this, if (ok) "Trimis la MyCinema → Links" else "Nu s-a putut trimite: NAS-ul nu răspunde", Toast.LENGTH_LONG).show()
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (ok) web.evaluateJavascript("try{setView('links')}catch(e){}", null)
            }
        }.start()
    }

    inner class Bridge {
        @JavascriptInterface
        fun play(url: String, title: String) {
            runOnUiThread {
                val i = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(url), "video/*")
                    putExtra("title", title)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val vlc = Intent(i).setPackage("org.videolan.vlc")
                try {
                    if (vlc.resolveActivity(packageManager) != null) startActivity(vlc)
                    else startActivity(Intent.createChooser(i, "Deschide cu"))
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "Instalează VLC pentru redare", Toast.LENGTH_LONG).show()
                }
            }
        }

        @JavascriptInterface
        fun exit() {
            runOnUiThread { finish() }
        }

        @JavascriptInterface
        fun version(): String = BuildConfig.VERSION_NAME
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (fullView != null) {
                chrome.onHideCustomView()
                return true
            }
            web.evaluateJavascript("(function(){try{return window.mycinemaBack?window.mycinemaBack():false}catch(e){return false}})()") { r ->
                if (r != "true") {
                    if (web.canGoBack()) web.goBack() else finish()
                }
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun checkUpdate() {
        Thread {
            try {
                val tag = latestRelease(REPO).getString("tag_name")
                val remote = releaseCode(tag) ?: return@Thread
                if (remote > BuildConfig.VERSION_CODE) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        AlertDialog.Builder(this)
                            .setTitle("Versiune nouă MyCinema")
                            .setMessage("Este disponibilă versiunea $tag. Actualizezi acum?")
                            .setPositiveButton("Actualizează") { _, _ -> downloadUpdate(tag) }
                            .setNegativeButton("Mai târziu", null)
                            .show()
                    }
                }
            } catch (_: Exception) {
            }
        }.start()
    }

    private fun downloadUpdate(tag: String) {
        val dir = File(getExternalFilesDir(null), "updates").apply { mkdirs() }
        val file = File(dir, "MyCinema.apk")
        if (file.exists()) file.delete()
        val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val req = DownloadManager.Request(Uri.parse("https://github.com/$REPO/releases/download/$tag/MyCinema.apk"))
            .setTitle("MyCinema")
            .setDestinationUri(Uri.fromFile(file))
        val id = dm.enqueue(req)
        Toast.makeText(this, "Se descarcă actualizarea…", Toast.LENGTH_SHORT).show()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) != id) return
                val status = dm.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    else null
                }
                if (status != null && status != DownloadManager.STATUS_SUCCESSFUL &&
                    status != DownloadManager.STATUS_FAILED) return
                unregisterReceiver(this)
                if (status != DownloadManager.STATUS_SUCCESSFUL || !file.isFile || file.length() == 0L) {
                    Toast.makeText(ctx, "Descărcarea a eșuat. Încearcă din nou.", Toast.LENGTH_LONG).show()
                    return
                }
                val uri = FileProvider.getUriForFile(this@MainActivity, "$packageName.files", file)
                try {
                    startActivity(Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                } catch (_: android.content.ActivityNotFoundException) {
                    Toast.makeText(ctx, "Nu există un instalator APK disponibil.", Toast.LENGTH_LONG).show()
                }
            }
        }
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
    }
}

internal fun releaseCode(tag: String): Int? {
    val prefix = "v1.0."
    if (!tag.startsWith(prefix, ignoreCase = true)) return null
    val digits = tag.drop(prefix.length)
    if (digits.any { it !in '0'..'9' }) return null
    return digits.toIntOrNull()?.takeIf { it > 0 }
}

internal fun needsReleasePage(status: Int): Boolean = status == 403 || status == 429

internal fun redirectedTag(repo: String, location: String?): String? {
    val prefix = "https://github.com/$repo/releases/tag/"
    if (location == null || !location.startsWith(prefix)) return null
    return location.removePrefix(prefix).takeIf { releaseCode(it) != null }
}

private fun latestRelease(repo: String): JSONObject {
    val api = URL("https://api.github.com/repos/$repo/releases/latest").openConnection() as HttpURLConnection
    try {
        api.connectTimeout = 10000
        api.readTimeout = 15000
        api.setRequestProperty("Accept", "application/vnd.github+json")
        val status = api.responseCode
        if (status == 200) return JSONObject(api.inputStream.bufferedReader().use { it.readText() })
        if (!needsReleasePage(status)) throw java.io.IOException("HTTP $status")
    } finally {
        api.disconnect()
    }

    // Public releases/latest redirects to the exact tag even when API requests are limited.
    val page = URL("https://github.com/$repo/releases/latest").openConnection() as HttpURLConnection
    try {
        page.instanceFollowRedirects = false
        page.connectTimeout = 10000
        page.readTimeout = 15000
        if (page.responseCode !in 301..303 && page.responseCode !in 307..308) {
            throw java.io.IOException("HTTP ${page.responseCode}")
        }
        val tag = redirectedTag(repo, page.getHeaderField("Location"))
            ?: throw java.io.IOException("Invalid release redirect")
        val apk = repo.substringAfter('/') + ".apk"
        val asset = JSONObject().put("name", apk)
            .put("browser_download_url", "https://github.com/$repo/releases/download/$tag/$apk")
        return JSONObject().put("tag_name", tag).put("assets", org.json.JSONArray().put(asset))
    } finally {
        page.disconnect()
    }
}
