package com.bluetoothtelecom.host

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import com.bluetoothtelecom.host.service.HostBluetoothService

/**
 * Short-lived transparent Activity used solely to gain window focus from the Foreground
 * Service notification action so Android 10+ allows reading the system clipboard.
 */
class ClipboardReadActivity : Activity() {

    private var handled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !handled) {
            handled = true
            val app = application as HostApplication
            val text = app.autoClipboardManager.readClipboard()
            val targetName = app.stateStore.state.value.connectedDeviceName ?: "thiết bị điều khiển"
            if (!text.isNullOrBlank()) {
                HostBluetoothService.sendClipboard(this, text)
                Toast.makeText(this, "Đã gửi clipboard sang $targetName", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Clipboard đang trống", Toast.LENGTH_SHORT).show()
            }
            finish()
        }
    }
}
