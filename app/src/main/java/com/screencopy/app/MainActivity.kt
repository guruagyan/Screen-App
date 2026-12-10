package com.screencopy.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.text.DateFormat
import java.util.Date

/** Home screen: turn the floating button on, read how it works, and open past copies. */
class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var toggle: Button
    private lateinit var list: LinearLayout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.parseColor("#3B5BDB")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }

        root.addView(TextView(this).apply {
            text = "ScreenCopy"
            textSize = 28f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#1F2A44"))
        })
        root.addView(TextView(this).apply {
            text = "Tap the floating ⧉ button on any screen to get an editable copy of it."
            textSize = 15f
            setTextColor(Color.parseColor("#55607A"))
            setPadding(0, dp(4), 0, dp(16))
        })

        status = TextView(this).apply {
            textSize = 15f
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        root.addView(status, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        toggle = Button(this).apply { setOnClickListener { onToggle() } }
        root.addView(toggle, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) })

        root.addView(TextView(this).apply {
            text = HELP
            textSize = 14f
            setTextColor(Color.parseColor("#3A4560"))
            setLineSpacing(0f, 1.25f)
            setPadding(0, dp(16), 0, dp(8))
        })

        root.addView(Button(this).apply {
            text = "Android 13+? Open App info to allow restricted settings"
            isAllCaps = false
            setOnClickListener {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                )
            }
        })

        root.addView(TextView(this).apply {
            text = "Your copies"
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#1F2A44"))
            setPadding(0, dp(22), 0, dp(8))
        })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#F4F6FB"))
            addView(root)
        })
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun serviceEnabled(): Boolean {
        if (ScreenCopyService.instance != null) return true
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val me = ComponentName(this, ScreenCopyService::class.java)
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabled)
        for (s in splitter) {
            val cn = ComponentName.unflattenFromString(s)
            if (cn != null && cn == me) return true
        }
        return false
    }

    private fun refresh() {
        val on = serviceEnabled()
        val svc = ScreenCopyService.instance
        val bubbleShown = svc?.isBubbleShown() == true
        status.background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(Color.parseColor(if (on) "#E6F4EA" else "#FFF4E5"))
        }
        status.setTextColor(Color.parseColor(if (on) "#1E6B34" else "#8A5300"))
        status.text = when {
            !on -> "Step 1: turn on the ScreenCopy service in Accessibility settings. That's what lets the floating button appear over other apps and read the screen."
            bubbleShown -> "✓ Floating button is on. Open any app and tap ⧉."
            else -> "Service is on, but the floating button is hidden."
        }
        toggle.text = when {
            !on -> "Open Accessibility settings"
            bubbleShown -> "Hide floating button"
            else -> "Show floating button"
        }
        renderList()
    }

    private fun onToggle() {
        val svc = ScreenCopyService.instance
        if (!serviceEnabled() || svc == null) {
            AlertDialog.Builder(this)
                .setTitle("Turn on ScreenCopy")
                .setMessage(
                    "In the next screen, open \"Installed apps\" (or \"Downloaded apps\"), tap ScreenCopy and switch it on.\n\n" +
                        "If the switch is greyed out (Android 13+), come back here, tap \"Open App info\", " +
                        "then ⋮ menu → \"Allow restricted settings\", and try again."
                )
                .setPositiveButton("Open settings") { _, _ ->
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }
        if (svc.isBubbleShown()) {
            svc.removeBubble(); CaptureStore.setBubbleEnabled(this, false)
        } else {
            svc.showBubble(); CaptureStore.setBubbleEnabled(this, true)
        }
        refresh()
    }

    private fun renderList() {
        list.removeAllViews()
        val items = CaptureStore.list(this)
        if (items.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "No copies yet."
                setTextColor(Color.parseColor("#7A849C"))
            })
            return
        }
        for (dir in items) list.addView(row(dir))
    }

    private fun row(dir: File): View {
        val meta = CaptureStore.meta(dir)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.WHITE)
            }
        }
        val thumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.parseColor("#E3E7F0"))
        }
        val shot = File(dir, "screen.png")
        if (shot.exists()) {
            val o = BitmapFactory.Options().apply { inSampleSize = 8 }
            BitmapFactory.decodeFile(shot.absolutePath, o)?.let { thumb.setImageBitmap(it) }
        }
        row.addView(thumb, LinearLayout.LayoutParams(dp(48), dp(96)))

        val name = meta?.optString("appName")?.takeIf { it.isNotBlank() } ?: "Screen"
        val time = meta?.optLong("time") ?: dir.lastModified()
        val n = meta?.optJSONArray("elements")?.length() ?: 0
        row.addView(TextView(this).apply {
            text = "$name\n${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(time))} · $n elements"
            textSize = 15f
            setTextColor(Color.parseColor("#1F2A44"))
            setPadding(dp(14), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))

        row.setOnClickListener {
            startActivity(Intent(this, EditorActivity::class.java).putExtra(EditorActivity.EXTRA_ID, dir.name))
        }
        row.setOnLongClickListener {
            AlertDialog.Builder(this)
                .setMessage("Delete this copy? This can't be undone.")
                .setPositiveButton("Delete") { _, _ -> CaptureStore.delete(dir); renderList() }
                .setNegativeButton("Cancel", null)
                .show()
            true
        }
        return LinearLayout(this).apply {
            setPadding(0, 0, 0, dp(10))
            addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    companion object {
        private const val HELP = """How it works
• Open any app and tap the ⧉ button. ScreenCopy reads the screen's text and layout and takes a screenshot, then opens the copy in the editor.
• In the editor, tap any text to select it, tap again to change the words. Drag to move, use the toolbar to resize, recolour, delete or add text, boxes and pictures.
• Export as a picture (PNG) or as an editable web page (HTML).
• Drag the button to move it. Long-press it to come back here.
• Apps that block screenshots (some banking apps) still give you their text and layout, on a plain background.
• Everything stays on your phone."""
    }
}
