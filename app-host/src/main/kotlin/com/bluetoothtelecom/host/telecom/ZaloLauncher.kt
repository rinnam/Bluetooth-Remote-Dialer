package com.bluetoothtelecom.host.telecom

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.bluetoothtelecom.protocol.PhoneNumberNormalizer
import com.bluetoothtelecom.protocol.ProtocolErrorCode

class ZaloLauncher(private val context: Context) {

    fun openProfile(rawPhoneNumber: String, isAppInForeground: Boolean): CallActionResult {
        val cleanPhone = PhoneNumberNormalizer.sanitizeForZalo(rawPhoneNumber)
        if (cleanPhone.isBlank()) {
            return CallActionResult.Failure(
                ProtocolErrorCode.CALL_FAILED,
                "Số điện thoại mở Zalo không hợp lệ"
            )
        }

        if (!isAppInForeground && !HostPermissionHelper.hasSystemAlertWindow(context)) {
            return CallActionResult.Failure(
                ProtocolErrorCode.NO_PERMISSION,
                "Máy A cần quyền Hiển thị trên ứng dụng khác (SYSTEM_ALERT_WINDOW) để mở Zalo khi chạy ngầm"
            )
        }

        val uri = Uri.parse("https://zalo.me/$cleanPhone")
        val zaloIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage("com.zing.zalo")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return try {
            context.startActivity(zaloIntent)
            CallActionResult.Success(cleanPhone)
        } catch (_: ActivityNotFoundException) {
            runCatching {
                val fallbackIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallbackIntent)
                CallActionResult.Success(cleanPhone)
            }.getOrElse { error ->
                CallActionResult.Failure(
                    ProtocolErrorCode.CALL_FAILED,
                    "Không thể mở Zalo hoặc trình duyệt: ${error.localizedMessage ?: "Lỗi hệ thống"}"
                )
            }
        } catch (error: Exception) {
            CallActionResult.Failure(
                ProtocolErrorCode.CALL_FAILED,
                "Không thể mở Zalo: ${error.localizedMessage ?: "Lỗi hệ thống"}"
            )
        }
    }
}
