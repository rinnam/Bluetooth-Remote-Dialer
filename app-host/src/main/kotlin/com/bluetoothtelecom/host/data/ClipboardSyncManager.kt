package com.bluetoothtelecom.host.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast

class ClipboardSyncManager(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())

    fun writeClipboard(text: String) {
        mainHandler.post {
            runCatching {
                val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    ?: return@runCatching
                manager.setPrimaryClip(ClipData.newPlainText("RemoteClipboard", text))
                Toast.makeText(context, "Đã nhận Clipboard từ Máy B", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun readClipboard(): String? {
        return runCatching {
            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return null
            val clip = manager.primaryClip ?: return null
            if (clip.itemCount <= 0) return null
            clip.getItemAt(0)?.coerceToText(context)?.toString()?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }
}
