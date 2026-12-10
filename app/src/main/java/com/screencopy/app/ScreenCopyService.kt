package com.screencopy.app

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * The heart of the app.
 *
 * Runs as an Accessibility Service so it can:
 *  1. draw a floating button over every other app (TYPE_ACCESSIBILITY_OVERLAY, no extra permission),
 *  2. read the structure of whatever screen is showing (text, positions, images, inputs),
 *  3. take a screenshot of it (Android 11+).
 * Those three things together become an editable copy, opened in [EditorActivity].
 */
class ScreenCopyService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: ScreenCopyService? = null
            private set
        private const val MAX_ELEMENTS = 2000
        private const val MAX_DEPTH = 80
    }

    private lateinit var wm: WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var bubble: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var busy = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        if (CaptureStore.bubbleEnabled(this)) showBubble()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) { /* not needed */ }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        removeBubble()
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        removeBubble()
        instance = null
        super.onDestroy()
    }

    fun isBubbleShown() = bubble != null

    // ------------------------------------------------------------------ floating button

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    @SuppressLint("ClickableViewAccessibility")
    fun showBubble() {
        if (bubble != null) return
        val size = dp(54)
        val view = TextView(this).apply {
            text = "⧉"
            textSize = 24f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            contentDescription = "Make an editable copy of this screen"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xE63B5BDB.toInt())
                setStroke(dp(2), Color.WHITE)
            }
            elevation = dp(6).toFloat()
        }
        val p = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.START
        val (sw, sh) = screenSize()
        val sx = CaptureStore.bubbleX(this)
        val sy = CaptureStore.bubbleY(this)
        p.x = if (sx >= 0) sx.coerceIn(0, sw - size) else sw - size - dp(8)
        p.y = if (sy >= 0) sy.coerceIn(0, sh - size) else sh / 3

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        var longPressed = false
        val longPress = Runnable {
            longPressed = true
            openApp()
        }

        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = p.x; startY = p.y
                    moved = false; longPressed = false
                    v.alpha = 0.75f
                    handler.postDelayed(longPress, 650)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!moved && (abs(dx) > dp(6) || abs(dy) > dp(6))) {
                        moved = true
                        handler.removeCallbacks(longPress)
                    }
                    if (moved) {
                        p.x = (startX + dx).toInt()
                        p.y = (startY + dy).toInt()
                        try { wm.updateViewLayout(v, p) } catch (_: Exception) {}
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPress)
                    v.alpha = 1f
                    if (moved) {
                        // snap to the nearest side
                        val (w, h) = screenSize()
                        p.x = if (p.x + size / 2 < w / 2) dp(4) else w - size - dp(4)
                        p.y = p.y.coerceIn(0, h - size)
                        try { wm.updateViewLayout(v, p) } catch (_: Exception) {}
                        CaptureStore.saveBubblePos(this, p.x, p.y)
                    } else if (!longPressed && e.actionMasked == MotionEvent.ACTION_UP) {
                        capture()
                    }
                }
            }
            true
        }

        try {
            wm.addView(view, p)
            bubble = view
            bubbleParams = p
        } catch (e: Exception) {
            Toast.makeText(this, "ScreenCopy: couldn't show the floating button", Toast.LENGTH_LONG).show()
        }
    }

    fun removeBubble() {
        bubble?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        bubble = null
    }

    private fun openApp() {
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(i)
    }

    @Suppress("DEPRECATION")
    private fun screenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.maximumWindowMetrics.bounds
            Pair(b.width(), b.height())
        } else {
            val m = DisplayMetrics()
            wm.defaultDisplay.getRealMetrics(m)
            Pair(m.widthPixels, m.heightPixels)
        }
    }

    // ------------------------------------------------------------------ capture

    fun capture() {
        if (busy) return
        busy = true
        // Hide our own button so it isn't in the screenshot.
        bubble?.visibility = View.INVISIBLE
        handler.postDelayed({ doCapture() }, 220)
    }

    private fun doCapture() {
        val id = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val dir = CaptureStore.dir(this, id).apply { mkdirs() }
        val (sw, sh) = screenSize()

        val json = JSONObject()
        json.put("id", id)
        json.put("time", System.currentTimeMillis())
        json.put("width", sw)
        json.put("height", sh)
        json.put("density", resources.displayMetrics.density.toDouble())

        val elements = JSONArray()
        var pkg = ""
        try {
            val wins = windows.sortedBy { it.layer }
            for (w in wins) {
                if (w.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
                val root = w.root ?: continue
                if (root.packageName?.toString() == packageName) continue
                if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION && pkg.isEmpty()) {
                    pkg = root.packageName?.toString() ?: ""
                }
                walk(root, elements, sw, sh, 0, w.type)
            }
        } catch (_: Exception) { }
        if (elements.length() == 0) {
            rootInActiveWindow?.let {
                pkg = it.packageName?.toString() ?: ""
                walk(it, elements, sw, sh, 0, AccessibilityWindowInfo.TYPE_APPLICATION)
            }
        }
        json.put("package", pkg)
        json.put("appName", appLabel(pkg))
        json.put("elements", elements)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            takeShot(dir, json)
        } else {
            json.put("hasScreenshot", false)
            json.put("screenshotError", "Screenshots need Android 11 or newer")
            finishCapture(dir, json)
        }
    }

    private fun appLabel(pkg: String): String = try {
        val ai = packageManager.getApplicationInfo(pkg, 0)
        packageManager.getApplicationLabel(ai).toString()
    } catch (_: Exception) {
        pkg
    }

    private fun walk(
        n: AccessibilityNodeInfo,
        out: JSONArray,
        sw: Int,
        sh: Int,
        depth: Int,
        windowType: Int
    ) {
        if (depth > MAX_DEPTH || out.length() >= MAX_ELEMENTS) return
        if (!n.isVisibleToUser) return
        val r = Rect()
        n.getBoundsInScreen(r)
        if (!r.intersect(0, 0, sw, sh)) return
        if (r.width() <= 1 || r.height() <= 1) return

        val text = n.text?.toString()?.takeIf { it.isNotBlank() }
        val desc = n.contentDescription?.toString()?.takeIf { it.isNotBlank() }
        val cls = n.className?.toString() ?: ""
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) n.hintText?.toString() else null

        val kind: String? = when {
            n.isEditable -> "input"
            text != null -> "text"
            cls.contains("Image", ignoreCase = true) -> "image"
            n.childCount == 0 && desc != null -> "image"
            else -> null
        }
        if (kind != null) {
            val o = JSONObject()
            o.put("kind", kind)
            o.put("x", r.left); o.put("y", r.top); o.put("w", r.width()); o.put("h", r.height())
            if (text != null) o.put("text", text)
            if (desc != null) o.put("desc", desc)
            if (hint != null) o.put("hint", hint)
            o.put("cls", cls.substringAfterLast('.'))
            if (n.isClickable) o.put("clickable", true)
            if (n.isCheckable) { o.put("checkable", true); o.put("checked", n.isChecked) }
            if (windowType == AccessibilityWindowInfo.TYPE_SYSTEM) o.put("system", true)
            n.viewIdResourceName?.let { o.put("vid", it.substringAfterLast('/')) }
            out.put(o)
        }
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            walk(c, out, sw, sh, depth + 1, windowType)
        }
    }

    private fun takeShot(dir: File, json: JSONObject) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                Thread {
                    var ok = false
                    try {
                        val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                        val bmp = hw?.copy(Bitmap.Config.ARGB_8888, false)
                        hw?.recycle()
                        result.hardwareBuffer.close()
                        if (bmp != null) {
                            FileOutputStream(File(dir, "screen.png")).use { os ->
                                bmp.compress(Bitmap.CompressFormat.PNG, 100, os)
                            }
                            json.put("shotWidth", bmp.width)
                            json.put("shotHeight", bmp.height)
                            bmp.recycle()
                            ok = true
                        }
                    } catch (_: Exception) { }
                    json.put("hasScreenshot", ok)
                    if (!ok) json.put("screenshotError", "Couldn't save the screenshot")
                    handler.post { finishCapture(dir, json) }
                }.start()
            }

            override fun onFailure(errorCode: Int) {
                json.put("hasScreenshot", false)
                json.put(
                    "screenshotError",
                    if (errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW)
                        "This app blocks screenshots, so only its text and layout were copied"
                    else "Screenshot failed (code $errorCode)"
                )
                finishCapture(dir, json)
            }
        })
    }

    private fun finishCapture(dir: File, json: JSONObject) {
        try {
            File(dir, "capture.json").writeText(json.toString())
        } catch (_: Exception) { }
        busy = false
        bubble?.visibility = View.VISIBLE
        val count = json.optJSONArray("elements")?.length() ?: 0
        if (count == 0 && !json.optBoolean("hasScreenshot")) {
            Toast.makeText(this, "Nothing could be copied from this screen", Toast.LENGTH_LONG).show()
            CaptureStore.delete(dir)
            return
        }
        val i = Intent(this, EditorActivity::class.java)
            .putExtra(EditorActivity.EXTRA_ID, json.getString("id"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        startActivity(i)
    }
}
