package com.eric.todo.alarm

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import com.eric.todo.MainActivity
import com.eric.todo.data.Settings
import com.eric.todo.data.TaskStore

/**
 * Keeps Android's alarm clock in step with the tasks that have an alarm.
 * Uses setAlarmClock: the most reliable kind of alarm (rings in battery saver / Doze,
 * shows the alarm icon in the status bar).
 */
object AlarmScheduler {

    const val ACTION_FIRE = "com.eric.todo.ALARM_FIRE"
    const val EXTRA_ID = "task_id"
    const val TEST_ID = "__test__"
    const val CHANNEL = "task_alarms_v1"

    /** An alarm counts as "due now" for this long after its time (e.g. phone was off). */
    private const val LATE_WINDOW = 2 * 60_000L

    fun createChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) != null) return
        val ch = NotificationChannel(CHANNEL, "Task alarms", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Full-screen alarms for tasks"
            setSound(null, null as AudioAttributes?)   // the ringing service plays the sound itself
            enableVibration(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setBypassDnd(true)
        }
        nm.createNotificationChannel(ch)
    }

    private fun firePI(context: Context, id: String): PendingIntent =
        PendingIntent.getBroadcast(
            context, id.hashCode(),
            Intent(context, AlarmReceiver::class.java)
                .setAction(ACTION_FIRE)
                .setData(Uri.parse("taskalarm://$id"))
                .putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun showPI(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context, 7001, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun schedule(context: Context, id: String, at: Long) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = firePI(context, id)
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)   // fallback: may be a little late
        } else {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, showPI(context)), pi)
        }
    }

    /** Sets every upcoming task alarm and cancels the ones that no longer apply. */
    @Synchronized
    fun rescheduleAll(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        val prefs = context.getSharedPreferences("alarms", Context.MODE_PRIVATE)
        val old = prefs.getStringSet("ids", emptySet()) ?: emptySet()
        val now = System.currentTimeMillis()
        val want = if (Settings.get(context).values.value.alarmsOn)
            TaskStore.all(context).filter { it.alarmAt > now - LATE_WINDOW && !it.done } else emptyList()
        val wantIds = want.map { it.id }.toSet()
        (old - wantIds).forEach { am.cancel(firePI(context, it)) }
        want.forEach { schedule(context, it.id, maxOf(it.alarmAt, now + 1_000)) }
        prefs.edit().putStringSet("ids", wantIds).apply()
    }

    /** Rings a sample alarm in [seconds] so you can check it works. */
    fun scheduleTest(context: Context, seconds: Int = 10) {
        schedule(context, TEST_ID, System.currentTimeMillis() + seconds * 1000L)
    }
}

/** Android calls this at alarm time; it starts the ringing service. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(AlarmScheduler.EXTRA_ID) ?: return
        ContextCompat.startForegroundService(context, AlarmService.intent(context, AlarmService.ACTION_RING, id))
    }
}

/** After a restart, an app update or a clock change, set the alarms again. */
class AlarmBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        TaskStore.init(context)
        AlarmScheduler.rescheduleAll(context)
    }
}
