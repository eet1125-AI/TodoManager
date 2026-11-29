package com.eric.todo.alarm

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.eric.todo.R
import com.eric.todo.data.Settings
import com.eric.todo.data.TaskStore
import com.eric.todo.sync.CloudSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Rings a task alarm until you answer it: loud alarm sound (even on silent), vibration,
 * a full-screen alarm page, and a notification that can't be swiped away.
 * If nobody answers in 10 minutes it snoozes itself and rings again 10 minutes later.
 */
class AlarmService : Service() {

    companion object {
        const val ACTION_RING = "ring"
        const val ACTION_DONE = "done"
        const val ACTION_SNOOZE = "snooze"
        const val ACTION_STOP = "stop"
        const val EXTRA_ID = "task_id"
        const val EXTRA_MINUTES = "minutes"
        private const val NOTIF_ID = 4242
        private const val RING_LIMIT = 10 * 60_000L      // stop ringing after 10 min…
        private const val AUTO_SNOOZE_MIN = 10           // …and ring again 10 min later

        private val _ringing = MutableStateFlow<String?>(null)
        /** Task id ringing right now (the alarm page watches this). */
        val ringing: StateFlow<String?> = _ringing.asStateFlow()

        fun intent(context: Context, action: String, id: String, minutes: Int = 0): Intent =
            Intent(context, AlarmService::class.java)
                .setAction(action)
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_MINUTES, minutes)

        fun textFor(context: Context, id: String): String =
            if (id == AlarmScheduler.TEST_ID) "Test alarm – this is how your task alarms look and sound"
            else TaskStore.all(context).firstOrNull { it.id == id }?.text ?: "Task alarm"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val queue = ArrayDeque<String>()
    private var current: String? = null
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var savedVolume = -1
    private var timeoutJob: Job? = null
    private var screenLock: PowerManager.WakeLock? = null
    private val overlay by lazy { AlarmOverlay(this) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        TaskStore.init(this)
        CloudSync.init(this)     // so "Done" on the other device stops this one too
        AlarmScheduler.createChannel(this)
        // Stop ringing if the task gets done, deleted or re-timed somewhere else (phone, tablet, web).
        scope.launch {
            TaskStore.tasks.collect { list ->
                val id = current ?: return@collect
                if (id == AlarmScheduler.TEST_ID) return@collect
                val t = list.firstOrNull { it.id == id }
                if (t == null || t.done || t.alarmAt == 0L || t.alarmAt > System.currentTimeMillis() + 60_000) finish(id)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val id = intent?.getStringExtra(EXTRA_ID)
        // Always go to the foreground right away (Android requires it within a few seconds).
        startInForeground(id ?: current ?: AlarmScheduler.TEST_ID)
        if (id == null) { stopIfIdle(); return START_NOT_STICKY }
        handle(action, id, intent?.getIntExtra(EXTRA_MINUTES, 10) ?: 10)
        return START_NOT_STICKY
    }

    private fun handle(action: String?, id: String, minutesArg: Int) {
        when (action) {
            ACTION_RING -> {
                val t = TaskStore.all(this).firstOrNull { it.id == id }
                val valid = id == AlarmScheduler.TEST_ID || (t != null && !t.done && t.alarmAt != 0L)
                if (valid && Settings.get(this).values.value.alarmsOn && id != current && id !in queue) {
                    queue.addLast(id)
                    if (current == null) ringNext()
                } else stopIfIdle()
            }
            ACTION_DONE -> {
                if (id != AlarmScheduler.TEST_ID) {
                    TaskStore.setDone(this, id, true)
                    TaskStore.setAlarm(this, id, 0)
                }
                finish(id)
            }
            ACTION_SNOOZE -> {
                val min = minutesArg.coerceAtLeast(1)
                if (id == AlarmScheduler.TEST_ID) AlarmScheduler.scheduleTest(this, min * 60)
                else TaskStore.setAlarm(this, id, System.currentTimeMillis() + min * 60_000L)
                finish(id)
            }
            ACTION_STOP -> {
                if (id != AlarmScheduler.TEST_ID) TaskStore.setAlarm(this, id, 0)   // alarm off, task stays on the list
                finish(id)
            }
        }
    }

    // ---- Ringing ---------------------------------------------------------

    private fun ringNext() {
        val id = queue.removeFirstOrNull() ?: run { stopIfIdle(); return }
        current = id
        _ringing.value = id
        startInForeground(id)
        startSound()
        startVibration()
        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TaskManager:alarm").apply { acquire(RING_LIMIT + 60_000) }
        // Turn the screen on.
        @Suppress("DEPRECATION")
        screenLock = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
            "TaskManager:screen",
        ).apply { acquire(60_000) }
        // Fill the screen: draw the alarm right on top of whatever is open (needs "Display over other apps")…
        if (android.provider.Settings.canDrawOverlays(this)) {
            val t = TaskStore.all(this).firstOrNull { it.id == id }
            overlay.show(
                text = textFor(this, id),
                listLine = t?.let { it.list.uppercase() + if (it.urgent) "  ·  URGENT" else "" },
            ) { act, minutes -> handle(act, id, minutes) }
        }
        // …and also open the alarm page (covers the lock screen).
        runCatching { startActivity(AlarmActivity.intent(this, id)) }
        timeoutJob?.cancel()
        timeoutJob = scope.launch {
            delay(RING_LIMIT)
            if (current == id) {
                // Nobody answered: ring again later instead of giving up.
                if (id == AlarmScheduler.TEST_ID) finish(id)
                else {
                    TaskStore.setAlarm(this@AlarmService, id, System.currentTimeMillis() + AUTO_SNOOZE_MIN * 60_000L)
                    finish(id)
                }
            }
        }
    }

    private fun finish(id: String) {
        queue.remove(id)
        if (current != id) return
        timeoutJob?.cancel()
        stopSound()
        overlay.hide()
        current = null
        _ringing.value = null
        if (queue.isNotEmpty()) ringNext() else stopIfIdle()
    }

    private fun stopIfIdle() {
        if (current != null || queue.isNotEmpty()) return
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startSound() {
        stopSound()
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        if (Settings.get(this).values.value.alarmFullVolume) {
            runCatching {
                savedVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
                am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            }
        }
        val uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)      // alarm sound: plays even on silent
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(this@AlarmService, uri)
                isLooping = true
                prepare()
                start()
            }
        }.getOrNull()
    }

    private fun startVibration() {
        vibrator = if (Build.VERSION.SDK_INT >= 31) {
            (getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(VIBRATOR_SERVICE) as Vibrator
        }
        val pattern = longArrayOf(0, 900, 500, 900, 500)
        runCatching {
            @Suppress("DEPRECATION")
            vibrator?.vibrate(
                VibrationEffect.createWaveform(pattern, 0),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
            )
        }
    }

    private fun stopSound() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        runCatching { vibrator?.cancel() }
        if (savedVolume >= 0) {
            runCatching {
                (getSystemService(AUDIO_SERVICE) as AudioManager).setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0)
            }
            savedVolume = -1
        }
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
        runCatching { if (screenLock?.isHeld == true) screenLock?.release() }
        screenLock = null
    }

    // ---- Notification ----------------------------------------------------

    private fun startInForeground(id: String) {
        val notif = buildNotification(id)
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, NOTIF_ID, notif, type)
    }

    private fun buildNotification(id: String): Notification {
        val text = textFor(this, id)
        val full = PendingIntent.getActivity(
            this, 9100, AlarmActivity.intent(this, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun action(act: String, code: Int, minutes: Int = 0) = PendingIntent.getService(
            this, code, intent(this, act, id, minutes),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, AlarmScheduler.CHANNEL)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle("⏰ Task alarm")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(full, true)
            .setContentIntent(full)
            .addAction(0, "Done ✓", action(ACTION_DONE, 9101))
            .addAction(0, "Snooze 10 min", action(ACTION_SNOOZE, 9102, 10))
            .build()
            .apply { flags = flags or Notification.FLAG_NO_CLEAR or Notification.FLAG_INSISTENT }
    }

    override fun onDestroy() {
        stopSound()
        overlay.hide()
        _ringing.value = null
        scope.cancel()
        super.onDestroy()
    }
}
