package app.autoattend.alarm

object AlarmContract {
    const val ACTION_FIRE = "app.autoattend.action.FIRE_ATTENDANCE_CALL"
    const val ACTION_RECONCILE = "app.autoattend.action.RECONCILE_ATTEMPT"
    const val EXTRA_OCCURRENCE = "occurrence_key"
    const val EXTRA_TOKEN = "attempt_token"

    const val REQUEST_CALL = 1001
    const val REQUEST_SHOW = 1002
    const val REQUEST_WATCHDOG = 1003
}
