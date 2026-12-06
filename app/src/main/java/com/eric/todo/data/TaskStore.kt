package com.eric.todo.data

import android.content.Context
import com.eric.todo.widget.TaskWidget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

const val BUSINESS = "Business"
const val PERSONAL = "Personal"
/** Not a real list: tasks from Business or Personal marked to get done today. */
const val TODAY = "Today"
/** Not a real list either: tasks parked for "one day" (no deadline). They leave Business/Personal until moved back. */
const val ONE_DAY = "One Day"
val LISTS = listOf(BUSINESS, PERSONAL)

data class Task(
    val id: String,
    val text: String,
    val list: String,          // BUSINESS or PERSONAL
    val done: Boolean = false,
    val count: Int = 1,        // how many times this task has been added (duplicates merged)
    val urgent: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val doneAt: Long = 0,
    val updatedAt: Long = 0,   // last change on any device (for sync); 0 = never changed since created
    val today: Boolean = false, // also on the To Do Today list
    val todayRank: Long = 0,    // order on the To Do Today list
    val alarmAt: Long = 0,      // when the alarm rings (epoch ms); 0 = no alarm
    val oneDay: Boolean = false, // parked on the One Day list (hidden from Business/Personal)
    val notes: String = "",      // extra details, added any time (📝 button)
    val attachments: List<Attachment> = emptyList(),   // files kept in Google Drive
)

/** A file attached to a task. The file itself lives in Google Drive ("To Do Manager Attachments" folder). */
data class Attachment(
    val id: String,       // Google Drive file id
    val name: String,
    val mime: String,
    val size: Long,
    val link: String,     // opens the file in Google Drive
    val addedAt: Long,
)

/** What an import should do with one incoming task. */
sealed interface ImportAction {
    data class AddNew(val text: String, val list: String, val urgent: Boolean, val count: Int, val notes: String = "") : ImportAction
    data class Merge(val intoId: String, val count: Int, val urgent: Boolean, val reopen: Boolean, val notes: String = "") : ImportAction
}

/**
 * All tasks, both lists, saved as tasks.json in the app's private storage.
 * List order = the order you see on screen (top = first).
 */
object TaskStore {

    private var file: File? = null
    private var deleted: Map<String, Long> = emptyMap()   // task id -> when it was deleted (so sync removes it everywhere)
    private var orderChangedAt: Long = 0                   // last drag/move (so sync keeps the newest order)
    private val _tasks = MutableStateFlow<List<Task>>(emptyList())
    val tasks: StateFlow<List<Task>> = _tasks.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        val f = File(context.applicationContext.filesDir, "tasks.json")
        file = f
        val state = runCatching { parseState(f.readText()) }.getOrNull()
        _tasks.value = state?.tasks ?: emptyList()
        deleted = state?.deleted ?: emptyMap()
        orderChangedAt = state?.orderChangedAt ?: 0
    }

    fun all(context: Context): List<Task> {
        init(context)
        return _tasks.value
    }

    fun open(context: Context, list: String): List<Task> = openIn(all(context), list)

    /** Open tasks shown on a tab: Business, Personal, Today or One Day. */
    fun openIn(all: List<Task>, list: String): List<Task> = when (list) {
        TODAY -> todayOpen(all)
        ONE_DAY -> all.filter { it.oneDay && !it.done }
        // Tasks sent to Today or parked on One Day leave their list until they come back.
        else -> all.filter { it.list == list && !it.done && !it.oneDay && !it.today }
    }

    /** Finished tasks shown under Done on a tab. */
    fun doneIn(all: List<Task>, list: String): List<Task> = when (list) {
        TODAY -> todayDone(all)
        ONE_DAY -> all.filter { it.oneDay && it.done }.sortedByDescending { it.doneAt }
        else -> all.filter { it.list == list && it.done }
    }

    /** Parks a task on One Day (off Today too), or brings it back to its own list. */
    fun setOneDay(context: Context, id: String, on: Boolean) = update(context) { all ->
        all.map {
            if (it.id != id) it
            else if (on) it.copy(oneDay = true, today = false, todayRank = 0)
            else it.copy(oneDay = false)
        }
    }

    @Synchronized
    private fun update(context: Context, transform: (List<Task>) -> List<Task>) {
        init(context)
        val prev = _tasks.value
        val next = transform(prev)
        val now = System.currentTimeMillis()

        // Stamp every task that changed, remember deletions and order changes, for Drive sync.
        val prevById = prev.associateBy { it.id }
        val stamped = next.map { t ->
            val p = prevById[t.id]
            if (p == null || p.copy(updatedAt = 0) != t.copy(updatedAt = 0)) t.copy(updatedAt = now) else t
        }
        val nextIds = stamped.map { it.id }.toSet()
        val removed = prev.filter { it.id !in nextIds }.map { it.id }
        deleted = SyncMerge.prune((deleted - nextIds) + removed.associateWith { now }, now)

        // Open tasks keep their order; done tasks go after, most recently done first.
        val ordered = stamped.filter { !it.done } + stamped.filter { it.done }.sortedByDescending { it.doneAt }
        val prevOrder = prev.filter { !it.done && it.id in nextIds }.map { it.id }
        val nextOrder = ordered.filter { !it.done && it.id in prevById }.map { it.id }
        if (prevOrder != nextOrder) orderChangedAt = now

        save(ordered)
        _tasks.value = ordered
        runCatching { TaskWidget.refresh(context.applicationContext) }
        runCatching { onLocalChange?.invoke() }
    }

    /** Called after every change made on this device (cloud sync sends it). */
    @Volatile var onLocalChange: (() -> Unit)? = null

    /** Same list in the order this app keeps it, for comparing two states. */
    fun normalized(state: SyncState): SyncState = state.copy(
        tasks = state.tasks.filter { !it.done } + state.tasks.filter { it.done }.sortedByDescending { it.doneAt },
    )

    private fun save(list: List<Task>) {
        val f = file!!
        val json = toJson(list, deleted, orderChangedAt)
        val tmp = File(f.parentFile, f.name + ".part")
        tmp.writeText(json)
        if (!tmp.renameTo(f)) {
            f.writeText(json)
            tmp.delete()
        }
    }

    // ---- Sync (phone + tablet) ---------------------------------------------

    @Synchronized
    fun syncState(context: Context): SyncState {
        init(context)
        return SyncState(_tasks.value, deleted, orderChangedAt)
    }

    /** Saves the merged result of a sync as-is (no new change stamps). */
    @Synchronized
    fun applySync(context: Context, state: SyncState) {
        init(context)
        val ordered = state.tasks.filter { !it.done } + state.tasks.filter { it.done }.sortedByDescending { it.doneAt }
        deleted = state.deleted
        orderChangedAt = state.orderChangedAt
        save(ordered)
        _tasks.value = ordered
        runCatching { TaskWidget.refresh(context.applicationContext) }
    }

    fun stateJson(state: SyncState): String = toJson(state.tasks, state.deleted, state.orderChangedAt)

    fun add(context: Context, text: String, list: String, urgent: Boolean = false, today: Boolean = false, oneDay: Boolean = false) {
        val t = cleanText(text)
        if (t.isEmpty()) return
        update(context) { all ->
            val rank = if (today) nextTodayRank(all) else 0
            listOf(Task(newId(), t, list, urgent = urgent, today = today, todayRank = rank, oneDay = oneDay)) + all   // new ones go on top
        }
    }

    /**
     * Adds a task sent by Claude (through the online inbox). The inbox item's id becomes the task id,
     * so if the phone, tablet and web all pick it up, sync sees one task, not three.
     * Returns false if it is already here or was already deleted.
     */
    fun addFromInbox(context: Context, id: String, text: String, list: String, today: Boolean, urgent: Boolean, oneDay: Boolean = false, notes: String = ""): Boolean {
        val t = cleanText(text)
        init(context)
        if (t.isEmpty() || id.isBlank() || _tasks.value.any { it.id == id } || deleted.containsKey(id)) return false
        val target = if (list.equals(PERSONAL, true)) PERSONAL else BUSINESS
        update(context) { all ->
            val rank = if (today) nextTodayRank(all) else 0
            val parked = !today && (oneDay || list.equals(ONE_DAY, true) || list.equals("someday", true))
            listOf(Task(id, t, target, urgent = urgent, today = today, todayRank = rank, oneDay = parked, notes = notes.trim())) + all
        }
        return true
    }

    // ---- To Do Today -------------------------------------------------------

    private fun nextTodayRank(all: List<Task>) = (all.filter { it.today }.maxOfOrNull { it.todayRank } ?: 0) + 1

    /** Open tasks on To Do Today, in their Today order. */
    fun todayOpen(all: List<Task>) = all.filter { it.today && !it.done }.sortedBy { it.todayRank }

    /** Today tasks checked off today (shown under Done on the Today tab). */
    fun todayDone(all: List<Task>): List<Task> {
        val start = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        return all.filter { it.today && it.done && it.doneAt >= start }.sortedByDescending { it.doneAt }
    }

    /** Puts a task on (or takes it off) To Do Today. It stays in its own list either way. */
    fun setToday(context: Context, id: String, on: Boolean) = update(context) { all ->
        val rank = nextTodayRank(all)
        // Sending a One Day task to Today brings it back onto its list.
        all.map { if (it.id == id) it.copy(today = on, todayRank = if (on) rank else 0, oneDay = if (on) false else it.oneDay) else it }
    }

    /** Adds a file (already uploaded to Drive) to a task. */
    fun addAttachment(context: Context, taskId: String, a: Attachment) = update(context) { all ->
        all.map { if (it.id == taskId && it.attachments.none { x -> x.id == a.id }) it.copy(attachments = it.attachments + a) else it }
    }

    /** Takes a file off a task (the file stays in the Drive folder). */
    fun removeAttachment(context: Context, taskId: String, fileId: String) = update(context) { all ->
        all.map { if (it.id == taskId && it.attachments.any { x -> x.id == fileId }) it.copy(attachments = it.attachments.filter { x -> x.id != fileId }) else it }
    }

    /** Saves a task's extra notes. */
    fun setNotes(context: Context, id: String, notes: String) = update(context) { all ->
        val n = notes.trimEnd()
        all.map { if (it.id == id && it.notes != n) it.copy(notes = n) else it }
    }

    /** Sets (or clears, with 0) a task's alarm. Snooze = a new time. */
    fun setAlarm(context: Context, id: String, at: Long) = update(context) { all ->
        all.map { if (it.id == id && it.alarmAt != at) it.copy(alarmAt = at) else it }
    }

    /** Sets the order of the To Do Today list (from drag and drop). */
    fun reorderToday(context: Context, ids: List<String>) = update(context) { all ->
        val rank = ids.withIndex().associate { (i, id) -> id to (i + 1).toLong() }
        all.map { t -> rank[t.id]?.let { if (t.todayRank != it) t.copy(todayRank = it) else t } ?: t }
    }

    /** Applies the reviewed import. New tasks go to the top of their list, in the order given. */
    fun applyImport(context: Context, actions: List<ImportAction>) = update(context) { current ->
        var list = current
        for (a in actions) {
            if (a is ImportAction.Merge) {
                list = list.map {
                    if (it.id != a.intoId) it
                    else it.copy(
                        count = it.count + a.count,
                        urgent = it.urgent || a.urgent,
                        done = if (a.reopen) false else it.done,
                        doneAt = if (a.reopen) 0 else it.doneAt,
                        notes = joinNotes(it.notes, a.notes),
                    )
                }
            }
        }
        val added = actions.filterIsInstance<ImportAction.AddNew>()
            .map { Task(newId(), cleanText(it.text), it.list, urgent = it.urgent, count = it.count, notes = it.notes.trim()) }
            .filter { it.text.isNotEmpty() }
        added + list
    }

    fun setDone(context: Context, id: String, done: Boolean) = update(context) { list ->
        val item = list.firstOrNull { it.id == id } ?: return@update list
        val rest = list.filter { it.id != id }
        if (done) rest + item.copy(done = true, doneAt = System.currentTimeMillis())
        else {
            // Back to the bottom of its open list
            val reopened = item.copy(done = false, doneAt = 0)
            rest.filter { !it.done } + reopened + rest.filter { it.done }
        }
    }

    fun toggle(context: Context, id: String) {
        val t = all(context).firstOrNull { it.id == id } ?: return
        setDone(context, id, !t.done)
    }

    fun edit(context: Context, id: String, text: String, urgent: Boolean, count: Int) = update(context) { list ->
        list.map {
            if (it.id == id) it.copy(text = cleanText(text).ifEmpty { it.text }, urgent = urgent, count = count.coerceAtLeast(1))
            else it
        }
    }

    fun moveToList(context: Context, id: String, newList: String) = update(context) { list ->
        val item = list.firstOrNull { it.id == id } ?: return@update list
        listOf(item.copy(list = newList)) + list.filter { it.id != id }   // top of the other list
    }

    fun delete(context: Context, id: String) = update(context) { list -> list.filter { it.id != id } }

    fun restore(context: Context, task: Task, index: Int) = update(context) { list ->
        list.toMutableList().apply { add(index.coerceIn(0, size), task) }
    }

    fun clearDone(context: Context, list: String) = update(context) { all ->
        if (list == ONE_DAY) all.map { if (it.done && it.oneDay) it.copy(oneDay = false) else it }   // stay done in their own list
        else if (list == TODAY) all.map { if (it.done && it.today) it.copy(today = false, todayRank = 0) else it }   // stay done in their own list
        else all.filter { !(it.done && it.list == list) }
    }

    /** Merges task [dropId] into [keepId]: counts add up, the text of [keepId] stays. */
    fun merge(context: Context, keepId: String, dropId: String, keepText: String? = null) = update(context) { list ->
        val drop = list.firstOrNull { it.id == dropId } ?: return@update list
        list.filter { it.id != dropId }.map {
            if (it.id == keepId) it.copy(
                count = it.count + drop.count,
                urgent = it.urgent || drop.urgent,
                text = keepText?.let(::cleanText)?.ifEmpty { null } ?: it.text,
                attachments = it.attachments + drop.attachments.filter { d -> it.attachments.none { x -> x.id == d.id } },
                notes = joinNotes(it.notes, drop.notes),
            ) else it
        }
    }

    /** Sets the order of one list's open tasks (from drag and drop). */
    fun reorder(context: Context, listName: String, openIds: List<String>) {
        when (listName) {
            TODAY -> reorderToday(context, openIds)
            ONE_DAY -> reorderSubset(context, openIds)
            else -> reorderList(context, listName, openIds)
        }
    }

    /** Puts [ids] in this order, using the same slots they already hold in the full list. */
    private fun reorderSubset(context: Context, ids: List<String>) = update(context) { all ->
        val set = ids.toSet()
        val byId = all.associateBy { it.id }
        val queue = ArrayDeque(ids.mapNotNull { byId[it] })
        all.map { if (it.id in set && queue.isNotEmpty()) queue.removeFirst() else it }
    }

    private fun reorderList(context: Context, listName: String, openIds: List<String>) = update(context) { all ->
        val byId = all.associateBy { it.id }
        val ordered = openIds.mapNotNull { byId[it] }.filter { !it.done && it.list == listName }
        val missing = all.filter { !it.done && it.list == listName && it.id !in openIds }
        val others = all.filter { it.done || it.list != listName }
        ordered + missing + others
    }

    enum class Move { TOP, BOTTOM }

    fun move(context: Context, id: String, move: Move) = update(context) { all ->
        val item = all.firstOrNull { it.id == id } ?: return@update all
        val rest = all.filter { it.id != id }
        when (move) {
            Move.TOP -> listOf(item) + rest
            Move.BOTTOM -> rest.filter { !it.done } + item + rest.filter { it.done }
        }
    }

    fun replaceAll(context: Context, tasks: List<Task>) = update(context) { tasks }

    fun shareText(listName: String): String = buildString {
        val open = openIn(_tasks.value, listName)
        append(when (listName) { TODAY -> "TO DO TODAY\n"; ONE_DAY -> "ONE DAY\n"; else -> listName.uppercase() + " TASKS\n" })
        open.forEachIndexed { i, t ->
            append("${i + 1}. ☐ ").append(t.text)
            if (t.urgent) append(" – URGENT")
            append("\n")
        }
    }

    // ---- Backup ---------------------------------------------------------

    fun backupJson(): String = toJson(_tasks.value, deleted, orderChangedAt)

    fun parseBackup(text: String): List<Task> = parseState(text).tasks

    // ---------------------------------------------------------------------

    private fun newId() = UUID.randomUUID().toString()

    /** Adds new notes under existing ones (skips them if already there). */
    fun joinNotes(a: String, b: String): String {
        val x = a.trim(); val y = b.trim()
        return when { y.isEmpty() || x.contains(y) -> x; x.isEmpty() -> y; else -> "$x\n\n$y" }
    }

    fun cleanText(s: String) = s.trim().replace(Regex("\\s+"), " ")

    /** Reads tasks.json, a backup, or the Drive sync file (all the same format). */
    fun parseState(text: String): SyncState {
        val root = JSONObject(text)
        require(root.has("tasks")) { "Not a To Do Manager file" }
        val del = root.optJSONObject("deleted")
        val deletedMap = buildMap {
            del?.keys()?.forEach { k -> put(k, del.optLong(k)) }
        }
        return SyncState(parse(root), deletedMap, root.optLong("order_changed_at"))
    }

    private fun parse(root: JSONObject): List<Task> {
        val arr = root.optJSONArray("tasks") ?: JSONArray()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Task(
                id = o.optString("id").ifEmpty { newId() },
                text = o.optString("text"),
                list = o.optString("list").let { if (it == PERSONAL) PERSONAL else BUSINESS },
                done = o.optBoolean("done"),
                count = o.optInt("count", 1).coerceAtLeast(1),
                urgent = o.optBoolean("urgent"),
                createdAt = o.optLong("created_at"),
                doneAt = o.optLong("done_at"),
                updatedAt = o.optLong("updated_at"),
                today = o.optBoolean("today"),
                todayRank = o.optLong("today_rank"),
                alarmAt = o.optLong("alarm_at"),
                oneDay = o.optBoolean("one_day"),
                notes = o.optString("notes"),
                attachments = o.optJSONArray("attachments")?.let { a ->
                    (0 until a.length()).mapNotNull { j ->
                        val x = a.optJSONObject(j) ?: return@mapNotNull null
                        val fid = x.optString("id")
                        if (fid.isEmpty()) null else Attachment(
                            id = fid, name = x.optString("name", "File"), mime = x.optString("mime"),
                            size = x.optLong("size"), link = x.optString("link"), addedAt = x.optLong("added_at"),
                        )
                    }
                } ?: emptyList(),
            )
        }.filter { it.text.isNotBlank() }
    }

    private fun toJson(list: List<Task>, deleted: Map<String, Long>, orderChangedAt: Long): String = JSONObject()
        .put("app", "To Do Manager")
        .put("version", 2)
        .put("order_changed_at", orderChangedAt)
        .put("deleted", JSONObject().apply { deleted.forEach { (k, v) -> put(k, v) } })
        .put("tasks", JSONArray().apply {
            list.forEach {
                put(JSONObject()
                    .put("id", it.id)
                    .put("text", it.text)
                    .put("list", it.list)
                    .put("done", it.done)
                    .put("count", it.count)
                    .put("urgent", it.urgent)
                    .put("created_at", it.createdAt)
                    .put("done_at", it.doneAt)
                    .put("updated_at", it.updatedAt)
                    .put("today", it.today)
                    .put("today_rank", it.todayRank)
                    .put("alarm_at", it.alarmAt)
                    .put("one_day", it.oneDay)
                    .put("notes", it.notes)
                    .put("attachments", JSONArray().apply {
                        it.attachments.forEach { a ->
                            put(JSONObject().put("id", a.id).put("name", a.name).put("mime", a.mime)
                                .put("size", a.size).put("link", a.link).put("added_at", a.addedAt))
                        }
                    }))
            }
        }).toString(2)
}
