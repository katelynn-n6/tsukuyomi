package com.example.tsukuyomi

import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import java.io.File

/**
 * Debug tool: renders the bottom screen's view tree into a PNG in the
 * shared Downloads folder (shell screencap is refused for presentation
 * displays). Nothing runs unless poked explicitly:
 *
 *   adb shell am broadcast -a com.example.tsukuyomi.CAPTURE_BOTTOM
 *   adb pull /sdcard/Download/bottom_<timestamp>.png
 */
class DebugCaptureReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val view = MainActivity.currentPresentation?.composeView ?: run {
            Log.d("Tsukuyomi", "capture: no presentation showing")
            return
        }
        if (view.width == 0 || view.height == 0) return
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))

        val name = "bottom_${System.currentTimeMillis()}.png"
        val saved = if (Build.VERSION.SDK_INT >= 29) {
            saveViaMediaStore(context, bmp, name)
        } else {
            saveToCache(context, bmp, name)
        }
        Log.d("Tsukuyomi", saved ?: "capture failed")
    }

    // Downloads via MediaStore: no permission needed, adb can pull it,
    // and it works on release builds too (run-as needs debuggable).
    private fun saveViaMediaStore(context: Context, bmp: Bitmap, name: String): String? {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "image/png")
        }
        val uri = context.contentResolver
            .insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        context.contentResolver.openOutputStream(uri)?.use {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        } ?: return null
        return "$name written to Downloads"
    }

    private fun saveToCache(context: Context, bmp: Bitmap, name: String): String? {
        val out = File(context.cacheDir, name)
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return out.path
    }
}
