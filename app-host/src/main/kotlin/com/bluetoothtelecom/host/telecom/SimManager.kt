package com.bluetoothtelecom.host.telecom

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import com.bluetoothtelecom.protocol.SimInfo

class SimManager(private val context: Context) {

    @SuppressLint("MissingPermission")
    fun getActiveSims(): List<SimInfo> {
        if (!HostPermissionHelper.hasReadPhoneState(context)) return emptyList()
        val subscriptionManager =
            context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
                ?: return emptyList()

        return runCatching {
            val activeList = subscriptionManager.activeSubscriptionInfoList ?: emptyList()
            activeList
                .sortedBy { it.simSlotIndex }
                .map { info ->
                    val display = info.displayName?.toString()?.takeIf { it.isNotBlank() }
                        ?: "SIM ${info.simSlotIndex + 1}"
                    val carrier = info.carrierName?.toString()?.takeIf { it.isNotBlank() }
                        ?: display
                    SimInfo(
                        subscriptionId = info.subscriptionId,
                        slotIndex = info.simSlotIndex,
                        displayName = display,
                        carrierName = carrier
                    )
                }
        }.getOrDefault(emptyList())
    }

    @SuppressLint("MissingPermission")
    fun findPhoneAccountHandle(subscriptionId: Int): PhoneAccountHandle? {
        if (!HostPermissionHelper.hasReadPhoneState(context)) return null
        val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            ?: return null
        val telephonyManager = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            ?: return null
        val subscriptionManager =
            context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager

        val handles = runCatching { telecomManager.callCapablePhoneAccounts }.getOrDefault(emptyList())
        if (handles.isEmpty()) return null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            handles.firstOrNull { handle ->
                runCatching { telephonyManager.getSubscriptionId(handle) == subscriptionId }
                    .getOrDefault(false)
            }?.let { return it }
        }

        val targetSubInfo = runCatching {
            subscriptionManager?.getActiveSubscriptionInfo(subscriptionId)
        }.getOrNull()

        handles.firstOrNull { handle ->
            val id = handle.id
            id == subscriptionId.toString() ||
                (targetSubInfo?.iccId != null && id.contains(targetSubInfo.iccId, ignoreCase = true))
        }?.let { return it }

        val activeSims = getActiveSims()
        val index = activeSims.indexOfFirst { it.subscriptionId == subscriptionId }
        return if (index in handles.indices && handles.size == activeSims.size) {
            handles[index]
        } else {
            null
        }
    }
}
