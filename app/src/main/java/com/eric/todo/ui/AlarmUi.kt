package com.eric.todo.ui

import android.Manifest
import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eric.todo.alarm.AlarmScheduler
import com.eric.todo.alarm.CalendarBridge
import com.eric.todo.data.Settings
import com.eric.todo.data.Task
import com.eric.todo.data.TaskStore
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** "Today 3:30 PM", "Tomorrow 8:00 AM", "Mon Dec 1 · 9:00 AM". */
fun alarmLabel(at: Long): String {
    val time = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(at))
    val day = Calendar.getInstance().apply { timeInMillis = at }
    val today = Calendar.getInstance()
    val tomorrow = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
    fun same(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    return when {
        same(day, today) -> "Today $time"
        same(day, tomorrow) -> "Tomorrow $time"
        else -> SimpleDateFormat("EEE MMM d", Locale.getDefault()).format(Date(at)) + " · $time"
    }
}

/** Small "⏰ Today 3:30 PM" tag under a task. */
@Composable
fun AlarmChip(task: Task) {
    if (task.alarmAt <= 0 || task.done) return
    val late = task.alarmAt < System.currentTimeMillis()
    Box(
        Modifier
            .background(if (late) UrgentRed else Color(0xFFB39DFF), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 2.dp),
    ) {
        Text(
            "⏰ " + alarmLabel(task.alarmAt),
            color = Color.Black,
            fontSize = (LocalTextSize.current * 0.65f).coerceIn(11f, 15f).sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

private fun at(dayOffset: Int, hour: Int, minute: Int = 0): Long = Calendar.getInstance().apply {
    add(Calendar.DAY_OF_YEAR, dayOffset)
    set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute)
    set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

/** Pick when a task's alarm rings: quick choices or any date and time. */
@Composable
fun AlarmPickerDialog(task: Task, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val now = System.currentTimeMillis()
    fun choose(time: Long) { TaskStore.setAlarm(context, task.id, time); onDismiss() }

    val choices = buildList {
        add("In 15 minutes" to now + 15 * 60_000L)
        add("In 1 hour" to now + 60 * 60_000L)
        if (at(0, 12) > now + 5 * 60_000L) add("Today 12:00 PM" to at(0, 12))
        if (at(0, 17) > now + 5 * 60_000L) add("Today 5:00 PM" to at(0, 17))
        add("Tomorrow 8:00 AM" to at(1, 8))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (task.alarmAt > 0) "Change alarm" else "Set alarm", fontSize = 24.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(task.text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, maxLines = 3)
                if (task.alarmAt > 0) Text("Now: ⏰ " + alarmLabel(task.alarmAt), style = MaterialTheme.typography.bodyLarge)
                choices.forEach { (label, time) ->
                    OutlinedButton(onClick = { choose(time) }, modifier = Modifier.fillMaxWidth().height(54.dp)) {
                        Text(label, fontSize = 19.sp)
                    }
                }
                Button(
                    onClick = {
                        val start = Calendar.getInstance().apply { if (task.alarmAt > now) timeInMillis = task.alarmAt }
                        DatePickerDialog(context, { _, y, m, d ->
                            TimePickerDialog(context, { _, h, min ->
                                val picked = Calendar.getInstance().apply {
                                    set(y, m, d, h, min, 0); set(Calendar.MILLISECOND, 0)
                                }.timeInMillis
                                choose(picked)
                            }, start.get(Calendar.HOUR_OF_DAY), start.get(Calendar.MINUTE), DateFormat.is24HourFormat(context)).show()
                        }, start.get(Calendar.YEAR), start.get(Calendar.MONTH), start.get(Calendar.DAY_OF_MONTH)).apply {
                            datePicker.minDate = now - 60_000
                        }.show()
                    },
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) { Text("Pick date & time…", fontSize = 19.sp) }
                if (task.alarmAt > 0) {
                    TextButton(onClick = { choose(0) }) { Text("Remove alarm", color = MaterialTheme.colorScheme.error, fontSize = 18.sp) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", fontSize = 18.sp) } },
    )
}

// ---- Settings: make alarms unmissable ------------------------------------------

private data class Check(val ok: Boolean, val label: String, val why: String, val fix: () -> Unit)

@Composable
fun AlarmSettingsSection(settings: Settings) {
    val context = LocalContext.current
    val values by settings.values.collectAsStateWithLifecycle()
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }   // re-check after coming back from Android settings
    var testMsg by remember { mutableStateOf<String?>(null) }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val calLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.all { it }) settings.setAlarmCalendar(true)
        tick++
    }

    val checks = remember(tick, values) { alarmChecks(context) { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) } }
    val allOk = checks.all { it.ok }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "Tap ⋮ on a task → Set alarm. At that time the phone rings full-screen with the task, even on silent and on the lock screen, " +
                "and keeps ringing until you hold DONE, snooze, or hold STOP. Unanswered alarms ring again every 10 minutes.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Ring alarms on this device", fontSize = 20.sp, modifier = Modifier.weight(1f))
            Switch(checked = values.alarmsOn, onCheckedChange = { settings.setAlarmsOn(it) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Full volume while ringing", fontSize = 20.sp)
                Text("Turns the alarm volume all the way up, then puts it back", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = values.alarmFullVolume, onCheckedChange = { settings.setAlarmFullVolume(it) })
        }

        Text(if (allOk) "✓ This device is set up for unmissable alarms" else "Finish setup so alarms can't be missed:",
            fontSize = 19.sp, fontWeight = FontWeight.Bold, color = if (allOk) PersonalGreen else UrgentRed)
        checks.forEach { c ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text((if (c.ok) "✓ " else "✗ ") + c.label, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                        color = if (c.ok) MaterialTheme.colorScheme.onSurface else UrgentRed)
                    Text(c.why, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!c.ok) OutlinedButton(onClick = c.fix) { Text("Turn on", fontSize = 16.sp) }
            }
        }

        Button(
            onClick = {
                AlarmScheduler.scheduleTest(context, 10)
                testMsg = if (allOk) "Test alarm rings in 10 seconds. Try it with the phone locked, and again while using another app."
                else "Test alarm rings in 10 seconds, but it may NOT fill the screen until every ✗ above is turned on."
            },
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("Test alarm (rings in 10 seconds)", fontSize = 18.sp) }
        testMsg?.let { Text(it, fontSize = 17.sp, fontWeight = FontWeight.Bold) }

        // Option B: Google Calendar → Galarm
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Also put alarms on Google Calendar", fontSize = 20.sp)
                Text(
                    "For Galarm: each alarm becomes a calendar event named \"${CalendarBridge.PREFIX.trim()} …\". In Galarm → Settings → " +
                        "Google Calendar, ring only for events that start with \"${CalendarBridge.PREFIX.trim()}\". Turn this on for ONE device only.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = values.alarmCalendar && CalendarBridge.hasPermission(context),
                onCheckedChange = { on ->
                    if (!on) settings.setAlarmCalendar(false)
                    else if (CalendarBridge.hasPermission(context)) settings.setAlarmCalendar(true)
                    else calLauncher.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
                },
            )
        }
    }
}

private fun alarmChecks(context: Context, askNotifications: () -> Unit): List<Check> {
    val pkg = Uri.parse("package:${context.packageName}")
    fun open(intent: Intent) {
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure {
            runCatching {
                context.startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
    val nm = context.getSystemService(NotificationManager::class.java)
    val list = mutableListOf<Check>()

    val notifOk = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    list += Check(notifOk && nm.areNotificationsEnabled(), "Notifications", "Needed to ring and to show the alarm") {
        if (!notifOk) askNotifications()
        else open(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName))
    }
    if (Build.VERSION.SDK_INT >= 34) {
        list += Check(nm.canUseFullScreenIntent(), "Full-screen alarms", "Lets the alarm fill the screen when the phone is locked") {
            open(Intent(AndroidSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg))
        }
    }
    list += Check(AndroidSettings.canDrawOverlays(context), "Display over other apps", "Fills the screen even while you're using the phone") {
        open(Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg))
    }
    if (Build.VERSION.SDK_INT in 31..32) {
        val am = context.getSystemService(AlarmManager::class.java)
        list += Check(am.canScheduleExactAlarms(), "Alarms & reminders", "Rings at the exact minute") {
            open(Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg))
        }
    }
    val pm = context.getSystemService(PowerManager::class.java)
    list += Check(pm.isIgnoringBatteryOptimizations(context.packageName), "No battery limits", "Stops Samsung battery saving from delaying alarms") {
        @Suppress("BatteryLife")
        open(Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg))
    }
    return list
}
