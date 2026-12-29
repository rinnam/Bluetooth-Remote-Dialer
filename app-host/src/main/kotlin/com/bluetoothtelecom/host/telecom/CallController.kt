package com.bluetoothtelecom.host.telecom

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.telecom.PhoneAccount
import android.telecom.TelecomManager
import com.bluetoothtelecom.host.data.RemoteCallTracker
import com.bluetoothtelecom.protocol.PhoneNumberNormalizer
import com.bluetoothtelecom.protocol.ProtocolErrorCode

sealed interface CallActionResult {
    data class Success(val sanitizedNumber: String? = null) : CallActionResult
    data class Failure(val errorCode: ProtocolErrorCode, val message: String) : CallActionResult
}

data class DualSimCheckResult(
    val hasMultipleCallingAccounts: Boolean,
    val hasDefaultOutgoingAccount: Boolean
) {
    val shouldWarnSelectDefaultSim: Boolean
        get() = hasMultipleCallingAccounts && !hasDefaultOutgoingAccount
}

class CallController(
    private val context: Context,
    private val remoteCallTracker: RemoteCallTracker,
    private val simManager: SimManager
) {

    @SuppressLint("MissingPermission")
    suspend fun placeCall(
        rawPhoneNumber: String,
        commandTimestamp: Long,
        subscriptionId: Int? = null
    ): CallActionResult {
        if (!HostPermissionHelper.hasCallPhone(context)) {
            return CallActionResult.Failure(
                ProtocolErrorCode.NO_PERMISSION,
                "Thiết bị SIM chưa được cấp quyền CALL_PHONE"
            )
        }

        val sanitized = PhoneNumberNormalizer.sanitizeForDial(rawPhoneNumber)
        if (sanitized.isBlank()) {
            return CallActionResult.Failure(
                ProtocolErrorCode.CALL_FAILED,
                "Số điện thoại không hợp lệ"
            )
        }

        // Persist tracking before initiating the call so CallLog matching works even for instant disconnects.
        remoteCallTracker.recordRemoteDial(sanitized, commandTimestamp)

        val uri = Uri.fromParts("tel", sanitized, null)
        val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        val phoneAccountHandle = subscriptionId?.let { simManager.findPhoneAccountHandle(it) }
        val extras = Bundle().apply {
            if (phoneAccountHandle != null) {
                putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, phoneAccountHandle)
            }
        }

        val placedViaTelecom = runCatching {
            if (telecomManager != null) {
                telecomManager.placeCall(uri, extras)
                true
            } else {
                false
            }
        }.getOrElse { false }

        if (placedViaTelecom) {
            return CallActionResult.Success(sanitized)
        }

        return runCatching {
            val intent = Intent(Intent.ACTION_CALL, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (phoneAccountHandle != null) {
                    putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, phoneAccountHandle)
                }
            }
            context.startActivity(intent)
            CallActionResult.Success(sanitized)
        }.getOrElse { error ->
            CallActionResult.Failure(
                ProtocolErrorCode.CALL_FAILED,
                "Không thể thực hiện cuộc gọi: ${error.localizedMessage ?: "Lỗi hệ thống"}"
            )
        }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    fun endCall(): CallActionResult {
        if (!HostPermissionHelper.hasAnswerPhoneCalls(context)) {
            return CallActionResult.Failure(
                ProtocolErrorCode.NO_PERMISSION,
                "Thiết bị SIM chưa được cấp quyền ANSWER_PHONE_CALLS"
            )
        }

        val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            ?: return CallActionResult.Failure(
                ProtocolErrorCode.CALL_FAILED,
                "TelecomManager không khả dụng"
            )

        return runCatching {
            val ended = telecomManager.endCall()
            if (ended) {
                CallActionResult.Success()
            } else {
                CallActionResult.Failure(
                    ProtocolErrorCode.CALL_FAILED,
                    "Không có cuộc gọi đang hoạt động để ngắt"
                )
            }
        }.getOrElse { error ->
            CallActionResult.Failure(
                ProtocolErrorCode.CALL_FAILED,
                "Ngắt cuộc gọi thất bại: ${error.localizedMessage ?: "Lỗi hệ thống"}"
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun checkDualSimStatus(): DualSimCheckResult {
        if (!HostPermissionHelper.hasReadPhoneState(context)) {
            return DualSimCheckResult(
                hasMultipleCallingAccounts = false,
                hasDefaultOutgoingAccount = true
            )
        }
        val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            ?: return DualSimCheckResult(false, true)

        return runCatching {
            val accounts = telecomManager.callCapablePhoneAccounts
            val defaultAccount = telecomManager.getDefaultOutgoingPhoneAccount(PhoneAccount.SCHEME_TEL)
            DualSimCheckResult(
                hasMultipleCallingAccounts = accounts.size > 1,
                hasDefaultOutgoingAccount = defaultAccount != null
            )
        }.getOrDefault(DualSimCheckResult(false, true))
    }
}
