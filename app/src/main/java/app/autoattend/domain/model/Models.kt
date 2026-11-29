package app.autoattend.domain.model

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class AccessBlocker { CALL_PHONE, DEFAULT_DIALER, EXACT_ALARM }

enum class AccessWarning {
    READ_PHONE_STATE,
    NOTIFICATIONS,
    BATTERY,
    FULL_SCREEN_INTENT,
}

data class PermissionSnapshot(
    val callPhone: Boolean,
    val readPhoneState: Boolean,
    val notifications: Boolean,
    val defaultDialer: Boolean,
    val exactAlarm: Boolean,
    val batteryUnrestricted: Boolean,
    val fullScreenIntent: Boolean,
) {
    fun armBlockers(): List<AccessBlocker> = buildList {
        if (!callPhone) add(AccessBlocker.CALL_PHONE)
        if (!defaultDialer) add(AccessBlocker.DEFAULT_DIALER)
        if (!exactAlarm) add(AccessBlocker.EXACT_ALARM)
    }

    val canArm: Boolean get() = armBlockers().isEmpty()

    fun warnings(): List<AccessWarning> = buildList {
        if (!readPhoneState) add(AccessWarning.READ_PHONE_STATE)
        if (!notifications) add(AccessWarning.NOTIFICATIONS)
        if (!batteryUnrestricted) add(AccessWarning.BATTERY)
        if (!fullScreenIntent) add(AccessWarning.FULL_SCREEN_INTENT)
    }
}

data class ScheduleConfig(
    val phoneNumber: String = "",
    val hour: Int = 9,
    val minute: Int = 0,
    val durationSec: Int = 20,
    val enabled: Boolean = false,
    val nextAlarmAtMillis: Long? = null,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
)

enum class AttemptPhase {
    NONE,
    PLACING,
    PLACED,
    IDENTIFIED,
    DISCONNECT_REQUESTED,
    FINISHED,
}

data class AttemptSnapshot(
    val occurrenceKey: Long = 0L,
    val token: String = "",
    val phoneNumber: String = "",
    val durationSec: Int = 20,
    val phase: AttemptPhase = AttemptPhase.NONE,
    val startedAtMillis: Long? = null,
    val identifiedAtMillis: Long? = null,
    val disconnectRequested: Boolean = false,
) {
    val isActive: Boolean
        get() = phase == AttemptPhase.PLACING ||
            phase == AttemptPhase.PLACED ||
            phase == AttemptPhase.IDENTIFIED ||
            phase == AttemptPhase.DISCONNECT_REQUESTED
}

enum class CallOutcome {
    COMPLETED,
    ENDED_EARLY,
    DISCONNECT_UNCONFIRMED,
    NOT_IDENTIFIED,
    FAILED_PERMISSION,
    FAILED_NOT_DIALER,
    FAILED_EXACT_ALARM,
    FAILED_PLACE_CALL,
    FAILED_LINE_BUSY,
    FAILED_NO_PHONE_ACCOUNT,
    FAILED_LINE_UNKNOWN,
    MISSED_WHILE_OFF,
    FAILED_UNKNOWN,
}

enum class OutcomeTone { SUCCESS, WARNING, FAILURE }

fun CallOutcome.tone(): OutcomeTone = when (this) {
    CallOutcome.COMPLETED,
    CallOutcome.ENDED_EARLY,
    -> OutcomeTone.SUCCESS

    CallOutcome.DISCONNECT_UNCONFIRMED,
    CallOutcome.NOT_IDENTIFIED,
    CallOutcome.MISSED_WHILE_OFF,
    -> OutcomeTone.WARNING

    else -> OutcomeTone.FAILURE
}

data class CallRecord(
    val id: Long = 0L,
    val occurrenceKey: Long,
    val token: String,
    val phoneNumber: String,
    val scheduledAtMillis: Long,
    val startedAtMillis: Long?,
    val endedAtMillis: Long?,
    val requestedDurationSec: Int,
    val actualDurationSec: Int?,
    val outcome: CallOutcome,
    val disconnectRequested: Boolean,
    val disconnectConfirmed: Boolean,
    val failureDetail: String?,
    val createdAtMillis: Long,
)

enum class CallDirection { INCOMING, OUTGOING, UNKNOWN }

enum class ObservedCallState { DIALING, CONNECTING, RINGING, ACTIVE, DISCONNECTED, OTHER }

data class ObservedCall(
    val callId: String,
    val handleRaw: String?,
    val direction: CallDirection,
    val state: ObservedCallState,
    val token: String?,
)

data class LineSnapshot(
    val inCall: Boolean,
    val hasOutgoingAccount: Boolean,
)
