package app.autoattend.telecom

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telecom.PhoneAccount
import android.telecom.TelecomManager
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import app.autoattend.domain.gateway.CallPlaceException
import app.autoattend.domain.gateway.CallPlacer
import app.autoattend.domain.gateway.DeviceLineStatus
import app.autoattend.domain.gateway.EmergencyDirectory
import app.autoattend.domain.model.LineSnapshot
import app.autoattend.domain.phone.PhoneNumbers
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

object AttendanceExtras {
    const val TOKEN = "app.autoattend.extra.TOKEN"
}

@Singleton
class AndroidEmergencyDirectory @Inject constructor(
    @ApplicationContext private val context: Context,
) : EmergencyDirectory {
    override fun isEmergency(rawNumber: String): Boolean {
        if (PhoneNumbers.isWellKnownEmergency(rawNumber)) return true
        val digits = rawNumber.filter { it.isDigit() }
        if (digits.isEmpty()) return false
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val telephony = context.getSystemService(TelephonyManager::class.java)
                telephony?.isEmergencyNumber(digits) == true || telephony?.isEmergencyNumber(rawNumber) == true
            } else {
                @Suppress("DEPRECATION")
                PhoneNumberUtils.isEmergencyNumber(digits)
            }
        } catch (error: Exception) {
            false
        }
    }
}

@Singleton
class TelecomLineStatus @Inject constructor(
    @ApplicationContext private val context: Context,
) : DeviceLineStatus {
    override fun snapshot(): LineSnapshot {
        val telecom = context.getSystemService(TelecomManager::class.java)
            ?: return LineSnapshot(inCall = true, hasOutgoingAccount = false)
        val inCall = try {
            telecom.isInCall
        } catch (error: SecurityException) {
            throw error
        }
        val account = try {
            telecom.getDefaultOutgoingPhoneAccount(PhoneAccount.SCHEME_TEL)
        } catch (error: SecurityException) {
            null
        }
        return LineSnapshot(inCall = inCall, hasOutgoingAccount = account != null)
    }
}

@Singleton
class TelecomCallPlacer @Inject constructor(
    @ApplicationContext private val context: Context,
) : CallPlacer {
    @SuppressLint("MissingPermission")
    override fun placeAttendanceCall(number: String, token: String) {
        val outgoing = Bundle().apply { putString(AttendanceExtras.TOKEN, token) }
        place(number, Bundle().apply { putBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS, outgoing) })
    }

    @SuppressLint("MissingPermission")
    override fun placeManualCall(number: String) {
        place(number, Bundle())
    }

    @SuppressLint("MissingPermission")
    private fun place(number: String, extras: Bundle) {
        val telecom = context.getSystemService(TelecomManager::class.java)
            ?: throw CallPlaceException("Phone service is unavailable on this device.")
        val account = try {
            telecom.getDefaultOutgoingPhoneAccount(PhoneAccount.SCHEME_TEL)
        } catch (error: SecurityException) {
            null
        }
        if (account == null && extras.containsKey(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS)) {
            throw CallPlaceException("This phone has no outgoing calling account, so the attendance call was not placed.")
        }
        if (account != null) {
            extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, account)
        }
        try {
            telecom.placeCall(Uri.fromParts("tel", number, null), extras)
        } catch (error: SecurityException) {
            throw CallPlaceException(
                "AutoAttend couldn't place the call. Set it as the default phone app and allow phone permission.",
            )
        } catch (error: IllegalArgumentException) {
            throw CallPlaceException("The phone service rejected that number.")
        }
    }
}
