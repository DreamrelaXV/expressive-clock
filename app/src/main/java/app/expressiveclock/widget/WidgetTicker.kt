package app.expressiveclock.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.os.Build

/**
 * Minute-aligned redraw for placed widgets.
 *
 * Relying only on the launcher's TextClock/AnalogClock is not enough: several launchers stop
 * ticking those views after the RemoteViews is applied, so the time freezes until something forces
 * a new update (resize, reconfigure). This alarm pushes a fresh update at each minute boundary.
 * It re-arms itself and always redraws (the minute only changes on the boundary, so the widget is
 * correct whenever the screen turns on). Doze can delay the alarm, so a runtime receiver also
 * redraws immediately on screen-on / unlock. It stops when no widget is placed.
 */
object WidgetTicker {
    const val ACTION_TICK = "app.expressiveclock.widget.ACTION_TICK"

    private fun pending(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 7301,
        Intent(context, ClockWidgetProvider::class.java).setAction(ACTION_TICK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun schedule(context: Context) {
        val app = context.applicationContext
        registerWakeRefresh(app)
        val alarms = app.getSystemService(AlarmManager::class.java) ?: return
        val now = System.currentTimeMillis()
        val next = (now / 60_000L + 1) * 60_000L
        try {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC, next, pending(app))
        } catch (_: SecurityException) {
            alarms.set(AlarmManager.RTC, next, pending(app))
        }
    }

    fun cancel(context: Context) {
        val app = context.applicationContext
        app.getSystemService(AlarmManager::class.java)?.cancel(pending(app))
    }

    @Volatile private var wakeReceiver: BroadcastReceiver? = null

    /** Idempotent. SCREEN_ON cannot be declared in the manifest, so register at runtime. */
    fun registerWakeRefresh(context: Context) {
        if (wakeReceiver != null) return
        val app = context.applicationContext
        synchronized(this) {
            if (wakeReceiver != null) return
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    if (!anyPlaced(c)) return
                    ClockWidgetProvider.refreshAll(c)
                    DigitalClockWidgetProvider.refreshAll(c)
                    schedule(c)
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                app.registerReceiver(receiver, filter)
            }
            wakeReceiver = receiver
        }
    }

    fun anyPlaced(context: Context): Boolean =
        ClockWidgetProvider.allPlacedWidgetIds(context).isNotEmpty()
}
