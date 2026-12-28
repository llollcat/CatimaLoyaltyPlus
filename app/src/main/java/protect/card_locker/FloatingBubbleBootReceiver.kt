package protect.card_locker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

class FloatingBubbleBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val prefs = context.getSharedPreferences(FloatingBubbleService.PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(FloatingBubbleService.KEY_ENABLED, false)) {
            return
        }
        if (!Settings.canDrawOverlays(context) || !FloatingBubblePolicy.hasUsageAccess(context)) {
            return
        }
        val serviceIntent = Intent(context, FloatingBubbleService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(context, serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
        } catch (_: RuntimeException) {
            prefs.edit().putBoolean(FloatingBubbleService.KEY_ENABLED, false).apply()
        }
    }
}
