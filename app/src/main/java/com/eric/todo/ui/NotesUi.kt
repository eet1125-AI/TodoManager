package com.eric.todo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.eric.todo.data.Task
import com.eric.todo.data.TaskStore

val NotesYellow = Color(0xFFFFD54F)
val FilesGray = Color(0xFFB0BEC5)

/** Small round button on a task row (📝 notes, 📎 files). Filled when the task already has some. */
@Composable
fun RowIconButton(emoji: String, filled: Boolean, color: Color, badge: Int = 0, description: String, onClick: () -> Unit) {
    val compact = LocalTextSize.current < 20
    val size: Dp = if (compact) 34.dp else 40.dp
    Box(
        Modifier.size(size + 4.dp).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(size - 4.dp)
                .background(if (filled) color else Color.Transparent, CircleShape)
                .border(2.dp, color, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(emoji, fontSize = if (compact) 14.sp else 17.sp)
        }
        if (badge > 1) {
            Box(
                Modifier.align(Alignment.TopEnd).background(color, CircleShape).padding(horizontal = 5.dp),
            ) { Text("$badge", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold) }
        }
    }
}

/**
 * Full-screen notes for one task: big readable text, tap Edit to change.
 * Empty notes open straight into typing. Leaving saves automatically.
 */
@Composable
fun NotesScreen(taskId: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val task: Task = TaskStore.tasks.collectAsState().value.firstOrNull { it.id == taskId } ?: run { onClose(); return }
    var editing by remember(taskId) { mutableStateOf(task.notes.isBlank()) }
    var draft by remember(taskId) { mutableStateOf(task.notes) }
    var files by remember { mutableStateOf(false) }
    if (files) AttachmentsDialog(task.id) { files = false }

    fun close() {
        if (editing && draft.trimEnd() != task.notes) TaskStore.setNotes(context, task.id, draft)
        onClose()
    }

    Dialog(onDismissRequest = { close() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BackHandler { close() }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(16.dp)) {
                // Header: close, list, title
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { close() }) { Text("✕  Close", fontSize = 18.sp) }
                    Spacer(Modifier.weight(1f))
                    Box(Modifier.background(listColor(task.list), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 3.dp)) {
                        Text(task.list.uppercase(), color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(task.text, fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(12.dp))

                if (editing) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = { Text("Add details: who, where, sizes, part numbers, phone numbers…", fontSize = 20.sp) },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 21.sp, lineHeight = 29.sp),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                } else {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(16.dp))
                            .clickable { editing = true }
                            .padding(16.dp),
                    ) {
                        Text(
                            task.notes,
                            fontSize = 22.sp, lineHeight = 31.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { files = true }, modifier = Modifier.weight(1f).height(56.dp)) {
                        Text(if (task.attachments.isEmpty()) "📎 Add file" else "📎 Files (${task.attachments.size})", fontSize = 17.sp)
                    }
                    if (editing) {
                        Button(
                            onClick = { TaskStore.setNotes(context, task.id, draft); editing = false },
                            modifier = Modifier.weight(1f).height(56.dp),
                        ) { Text("Save", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                    } else {
                        Button(onClick = { draft = task.notes; editing = true }, modifier = Modifier.weight(1f).height(56.dp)) {
                            Text("✏️ Edit notes", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
