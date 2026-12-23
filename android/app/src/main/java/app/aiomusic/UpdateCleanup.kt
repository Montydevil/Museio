package app.aiomusic

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class UpdateCleanup : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            Updater.cleanup(context.applicationContext)
        }
    }
}
