package com.screencopy.app

import android.content.Context
import org.json.JSONObject
import java.io.File

/** Where captures live: filesDir/captures/<id>/{capture.json, screen.png, edits.json} */
object CaptureStore {

    fun root(ctx: Context): File = File(ctx.filesDir, "captures").apply { mkdirs() }

    fun dir(ctx: Context, id: String): File = File(root(ctx), id)

    fun list(ctx: Context): List<File> =
        root(ctx).listFiles()
            ?.filter { it.isDirectory && File(it, "capture.json").exists() }
            ?.sortedByDescending { it.name }
            ?: emptyList()

    fun meta(dir: File): JSONObject? = try {
        JSONObject(File(dir, "capture.json").readText())
    } catch (e: Exception) {
        null
    }

    fun delete(dir: File) {
        dir.deleteRecursively()
    }

    // --- small prefs helpers ---
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("screencopy", Context.MODE_PRIVATE)

    fun bubbleEnabled(ctx: Context) = prefs(ctx).getBoolean("bubble", true)
    fun setBubbleEnabled(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("bubble", on).apply()

    fun bubbleX(ctx: Context) = prefs(ctx).getInt("bx", -1)
    fun bubbleY(ctx: Context) = prefs(ctx).getInt("by", -1)
    fun saveBubblePos(ctx: Context, x: Int, y: Int) =
        prefs(ctx).edit().putInt("bx", x).putInt("by", y).apply()
}
