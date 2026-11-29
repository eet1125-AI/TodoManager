package com.eric.todo

import android.app.Application
import com.eric.todo.alarm.AlarmScheduler
import com.eric.todo.alarm.CalendarBridge
import com.eric.todo.data.Settings
import com.eric.todo.data.TaskStore
import com.eric.todo.sync.CloudSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Starts once per app launch: loads tasks, starts sync, and keeps alarms set whenever tasks change. */
class TaskApp : Application() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        TaskStore.init(this)
        CloudSync.init(this)
        AlarmScheduler.createChannel(this)

        val settings = Settings.get(this)
        scope.launch {
            combine(TaskStore.tasks, settings.values) { tasks, v ->
                // Only what matters for alarms, so typing in other tasks doesn't reschedule.
                Triple(
                    tasks.filter { it.alarmAt > 0 && !it.done }.map { Triple(it.id, it.alarmAt, it.text) },
                    v.alarmsOn,
                    v.alarmCalendar,
                )
            }.distinctUntilChanged().collect {
                runCatching { AlarmScheduler.rescheduleAll(this@TaskApp) }
                runCatching { CalendarBridge.sync(this@TaskApp) }
            }
        }
    }
}
