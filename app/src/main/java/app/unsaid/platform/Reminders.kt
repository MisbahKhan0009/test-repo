package app.unsaid.platform

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.unsaid.MainActivity
import app.unsaid.R
import app.unsaid.UnsaidApp
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Optional local reminders (FR-030). Off by default. Entirely on-device (AlarmManager); no network.
 * The notification text is a fixed generic string: it never contains entry content, mood or recording info.
 * Inexact alarms are used on purpose so no exact-alarm permission is required.
 */
object Reminders {
    const val CHANNEL = "reminders"
    const val TEXT = "A moment for yourself?"
    private const val REQ = 4711

    /** Next occurrence of hour:minute strictly after [now]. Pure, unit-testable. */
    fun nextTrigger(hour: Int, minute: Int, now: LocalDateTime): LocalDateTime {
        val today = now.toLocalDate().atTime(hour, minute)
        return if (today.isAfter(now)) today else today.plusDays(1)
    }

    private fun pi(ctx: Context) = PendingIntent.getBroadcast(
        ctx, REQ, Intent(ctx, ReminderReceiver::class.java).setPackage(ctx.packageName),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun schedule(ctx: Context, hour: Int, minute: Int) {
        val zone = ZoneId.systemDefault()
        val at = nextTrigger(hour, minute, LocalDateTime.now(zone)).atZone(zone).toInstant().toEpochMilli()
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(ctx))
    }

    fun cancel(ctx: Context) {
        (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pi(ctx))
        NotificationManagerCompat.from(ctx).cancel(REQ)
    }

    internal fun notify(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_LOW).apply {
                description = "A gentle, optional reminder. It never shows what you wrote."
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            })
        }
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle("Unsaid").setContentText(TEXT)
            .setContentIntent(open).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_notification).setContentTitle("Unsaid").build())
            .build()
        try { NotificationManagerCompat.from(ctx).notify(REQ, n) } catch (_: SecurityException) { /* permission revoked */ }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val s = (context.applicationContext as UnsaidApp).container.settings.state.value
        if (!s.remindersEnabled) return
        Reminders.notify(context)
        Reminders.schedule(context, s.reminderHour, s.reminderMinute) // next day
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val s = (context.applicationContext as UnsaidApp).container.settings.state.value
        if (s.remindersEnabled) Reminders.schedule(context, s.reminderHour, s.reminderMinute)
    }
}
