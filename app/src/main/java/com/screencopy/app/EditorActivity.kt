package com.screencopy.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.Toast
import java.io.File

/** Hosts the HTML editor (assets/editor.html) and gives it a small bridge to the phone. */
class EditorActivity : Activity() {

    companion object {
        const val EXTRA_ID = "id"
        private const val PICK_IMAGE = 41
    }

    private lateinit var web: WebView
    private lateinit var dir: File
    private var fileCallback: ValueCallback<Array<Uri>>? = null

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(EXTRA_ID)
        if (id == null) { finish(); return }
        dir = CaptureStore.dir(this, id)
        if (!File(dir, "capture.json").exists()) { finish(); return }

        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = true
        web.addJavascriptInterface(Bridge(), "Android")
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                view: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                params: WebChromeClient.FileChooserParams?
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                val pick = Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
                    .addCategory(Intent.CATEGORY_OPENABLE)
                return try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(Intent.createChooser(pick, "Choose a picture"), PICK_IMAGE)
                    true
                } catch (e: Exception) {
                    fileCallback = null
                    false
                }
            }
        }
        setContentView(web)
        web.loadUrl("file:///android_asset/editor.html")
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == PICK_IMAGE) {
            fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
            fileCallback = null
            return
        }
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        web.evaluateJavascript("window.flushSave && window.flushSave()") { finish() }
    }

    override fun onDestroy() {
        if (::web.isInitialized) web.destroy()
        super.onDestroy()
    }

    private fun toast(msg: String) = runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }

    private fun share(uri: Uri, mime: String) = runOnUiThread {
        val send = Intent(Intent.ACTION_SEND).setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, "Share copy"))
    }

    private fun saveToMediaStore(bytes: ByteArray, name: String, mime: String, image: Boolean): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                (if (image) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS) + "/ScreenCopy"
            )
        }
        val collection = if (image) MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        else MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val uri = contentResolver.insert(collection, values) ?: return null
        contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        return uri
    }

    inner class Bridge {
        @JavascriptInterface
        fun getCapture(): String = try { File(dir, "capture.json").readText() } catch (e: Exception) { "" }

        @JavascriptInterface
        fun getEdits(): String = try {
            val f = File(dir, "edits.json"); if (f.exists()) f.readText() else ""
        } catch (e: Exception) { "" }

        @JavascriptInterface
        fun getScreenshot(): String = try {
            val f = File(dir, "screen.png")
            if (!f.exists()) "" else
                "data:image/png;base64," + Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
        } catch (e: Exception) { "" }

        @JavascriptInterface
        fun save(json: String) {
            try { File(dir, "edits.json").writeText(json) } catch (_: Exception) { }
        }

        @JavascriptInterface
        fun exportPng(dataUrl: String, name: String) {
            try {
                val bytes = Base64.decode(dataUrl.substringAfter(","), Base64.DEFAULT)
                val uri = saveToMediaStore(bytes, "$name.png", "image/png", true)
                if (uri == null) toast("Couldn't save the picture") else {
                    toast("Saved to Pictures/ScreenCopy")
                    share(uri, "image/png")
                }
            } catch (e: Exception) { toast("Export failed: ${e.message}") }
        }

        @JavascriptInterface
        fun exportHtml(html: String, name: String) {
            try {
                val uri = saveToMediaStore(html.toByteArray(), "$name.html", "text/html", false)
                if (uri == null) toast("Couldn't save the page") else {
                    toast("Saved to Download/ScreenCopy")
                    share(uri, "text/html")
                }
            } catch (e: Exception) { toast("Export failed: ${e.message}") }
        }

        @JavascriptInterface
        fun copyText(text: String) {
            runOnUiThread {
                val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("ScreenCopy", text))
                Toast.makeText(this@EditorActivity, "Text copied", Toast.LENGTH_SHORT).show()
            }
        }

        @JavascriptInterface
        fun toastMsg(msg: String) = toast(msg)

        @JavascriptInterface
        fun close() = runOnUiThread { finish() }
    }
}
