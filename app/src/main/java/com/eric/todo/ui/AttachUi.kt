package com.eric.todo.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.eric.todo.data.Attachment
import com.eric.todo.data.Task
import com.eric.todo.data.TaskStore
import com.eric.todo.drive.DriveFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Uploads keep going even if the attachments window is closed. */
object AttachJobs {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** task id -> what is happening ("Uploading report.pdf… 40%", or an error) */
    val status = MutableStateFlow<Map<String, String>>(emptyMap())

    private fun set(taskId: String, msg: String?) {
        status.value = if (msg == null) status.value - taskId else status.value + (taskId to msg)
    }

    fun upload(activity: Activity, taskId: String, uris: List<Uri>, names: List<String?> = emptyList()) {
        scope.launch {
            var failed = false
            for ((i, uri) in uris.withIndex()) {
                set(taskId, "Uploading${if (uris.size > 1) " ${i + 1} of ${uris.size}" else ""}…")
                try {
                    val a = DriveFiles.upload(activity, uri, names.getOrNull(i)) { pct ->
                        set(taskId, "Uploading${if (uris.size > 1) " ${i + 1} of ${uris.size}" else ""}… $pct%")
                    }
                    TaskStore.addAttachment(activity.applicationContext, taskId, a)
                } catch (e: Exception) {
                    failed = true
                    set(taskId, "⚠ " + (e.message ?: "Upload failed"))
                    break
                }
            }
            if (!failed) set(taskId, null)
        }
    }

    fun clearError(taskId: String) = set(taskId, null)
}

fun Context.findActivity(): Activity? {
    var c = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** Small "📎 2" chip shown on a task that has files. */
@Composable
fun AttachChip(task: Task, size: Float) {
    if (task.attachments.isEmpty()) return
    Box(Modifier.background(Color(0xFFCFD8DC), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 2.dp)) {
        Text("📎 ${task.attachments.size}", color = Color.Black, fontSize = size.sp, fontWeight = FontWeight.ExtraBold)
    }
}

/** The attachments window: see, open, add and remove files on one task. */
@Composable
fun AttachmentsDialog(taskId: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val activity = context.findActivity()
    val task = TaskStore.tasks.collectAsState().value.firstOrNull { it.id == taskId }
    val status = AttachJobs.status.collectAsState().value[taskId]
    var photoUri by rememberSaveable { mutableStateOf<String?>(null) }
    var photoName by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmRemove by remember { mutableStateOf<Attachment?>(null) }

    // Google's "allow access to Drive" page (first time only).
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        DriveFiles.onConsentResult(if (r.resultCode == Activity.RESULT_OK) r.data else null)
    }
    DisposableEffect(Unit) {
        DriveFiles.consentLauncher = { consent.launch(it) }
        onDispose { }
    }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty() && activity != null) AttachJobs.upload(activity, taskId, uris)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = photoUri
        if (ok && u != null && activity != null) AttachJobs.upload(activity, taskId, listOf(Uri.parse(u)), listOf(photoName))
    }

    if (task == null) return

    confirmRemove?.let { a ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Remove attachment?", fontSize = 22.sp) },
            text = { Text("\"${a.name}\" comes off this task. The file stays in your Google Drive folder \"${DriveFiles.FOLDER_NAME}\".", fontSize = 18.sp) },
            confirmButton = { Button(onClick = { TaskStore.removeAttachment(context, taskId, a.id); confirmRemove = null }) { Text("Remove", fontSize = 18.sp) } },
            dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text("Cancel", fontSize = 18.sp) } },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("📎 Attachments", fontSize = 24.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(task.text, fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (task.attachments.isEmpty()) {
                    Text("No files yet. Add a Word file, PDF, picture or anything else. Files are kept in your Google Drive.", fontSize = 17.sp)
                }
                task.attachments.forEach { a ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                            .clickable { DriveFiles.open(context, a) }
                            .padding(start = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(DriveFiles.icon(a.mime, a.name), fontSize = 24.sp)
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Text(a.name, fontSize = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            val sub = listOf(DriveFiles.sizeLabel(a.size), "tap to open").filter { it.isNotEmpty() }.joinToString(" · ")
                            Text(sub, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { confirmRemove = a }) { Text("✕", fontSize = 20.sp) }
                    }
                }
                if (status != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(status, fontSize = 16.sp, modifier = Modifier.weight(1f),
                            color = if (status.startsWith("⚠")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                        if (status.startsWith("⚠")) TextButton(onClick = { AttachJobs.clearError(taskId) }) { Text("OK") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { pickFiles.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                        Text("Add file", fontSize = 18.sp)
                    }
                    OutlinedButton(onClick = {
                        val stamp = SimpleDateFormat("yyyy-MM-dd HHmm", Locale.US).format(Date())
                        val dir = File(context.cacheDir, "photos").apply { mkdirs() }
                        val f = File(dir, "attach_${System.currentTimeMillis()}.jpg")
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                        photoUri = uri.toString()
                        photoName = "Photo $stamp.jpg"
                        camera.launch(uri)
                    }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                        Text("Take photo", fontSize = 18.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done", fontSize = 18.sp) } },
    )
}
