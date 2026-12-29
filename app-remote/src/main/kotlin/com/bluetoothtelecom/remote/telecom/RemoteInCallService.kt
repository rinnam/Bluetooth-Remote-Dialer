package com.bluetoothtelecom.remote.telecom

import android.content.Intent
import android.telecom.Call
import android.telecom.InCallService
import com.bluetoothtelecom.protocol.PhoneNumberNormalizer
import com.bluetoothtelecom.remote.RemoteApplication

/**
 * Required [InCallService] implementation so Android registers App B as an eligible
 * Default Dialer ([android.app.role.RoleManager.ROLE_DIALER]).
 *
 * If a local Telecom outgoing call is unexpectedly routed to this service, it immediately
 * disconnects the local call and forwards the number via Bluetooth to App A.
 */
class RemoteInCallService : InCallService() {

    override fun onBind(intent: Intent?) = super.onBind(intent)

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        val details = call.details ?: return
        val isOutgoing = details.callDirection == Call.Details.DIRECTION_OUTGOING
        val handleNumber = details.handle?.schemeSpecificPart

        if (isOutgoing && !handleNumber.isNullOrBlank()) {
            val sanitized = PhoneNumberNormalizer.sanitizeForDial(handleNumber)
            if (sanitized.isNotBlank()) {
                call.disconnect()
                val app = application as? RemoteApplication
                app?.bluetoothManager?.requestDialAsync(sanitized)
            }
        }
    }
}
