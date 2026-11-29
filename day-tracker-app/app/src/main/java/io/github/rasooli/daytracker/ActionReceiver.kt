package io.github.rasooli.daytracker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == ACTION_TOGGLE) {
            Store.toggleToday(ctx, intent.getIntExtra(EXTRA_ID, -1))
        }
        // Every action (toggle, midnight, boot, time change, swipe-away) ends in a full refresh.
        Notifier.refreshAll(ctx)
        MainActivity.current?.reload()
    }

    companion object {
        const val ACTION_TOGGLE = "io.github.rasooli.daytracker.TOGGLE"
        const val ACTION_REFRESH = "io.github.rasooli.daytracker.REFRESH"
        const val EXTRA_ID = "id"
    }
}
