package app.autoattend.telecom

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class InCallActionReceiver : BroadcastReceiver() {
    @Inject lateinit var registry: LiveCallRegistry

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(InCallActions.EXTRA_CALL_ID) ?: return
        when (intent.action) {
            InCallActions.ANSWER -> registry.answer(id)
            InCallActions.REJECT -> registry.reject(id)
            InCallActions.HANGUP -> registry.userHangup(id)
        }
    }
}
