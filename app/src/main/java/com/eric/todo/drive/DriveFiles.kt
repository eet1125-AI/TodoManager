package com.eric.todo.drive

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.activity.result.IntentSenderRequest
import com.eric.todo.data.Attachment
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Task attachments in Google Drive.
 *
 * Files go into one folder in your Drive, "To Do Manager Attachments" (it was "Task Manager
 * Attachments" before the rename; that folder is found and renamed the first time). The app only asks for the
 * "drive.file" permission: it can see and change only the files it (or the web page) put there,
 * nothing else in your Drive.
 */
object DriveFiles {

    const val FOLDER_NAME = "To Do Manager Attachments"
    private const val OLD_FOLDER_NAME = "Task Manager Attachments"
    private const val SCOPE = "https://www.googleapis.com/auth/drive.file"
    private const val API = "https://www.googleapis.com/drive/v3"
    private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"

    class NeedsSetup(msg: String) : Exception(msg)

    /** Set by the screen: shows Google's "allow access" page and returns its answer. */
    @Volatile var consentLauncher: ((IntentSenderRequest) -> Unit)? = null
    private var pendingConsent: CompletableDeferred<Intent?>? = null

    /** The screen calls this with the result of Google's "allow access" page. */
    fun onConsentResult(data: Intent?) {
        pendingConsent?.complete(data)
        pendingConsent = null
    }

    @Volatile private var folderId: String? = null

    /** A Google access token for Drive. Shows Google's sign-in/consent page the first time. */
    suspend fun token(activity: Activity): String {
        val client = Identity.getAuthorizationClient(activity)
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE))).build()
        val result: AuthorizationResult = try {
            client.authorize(request).await()
        } catch (e: Exception) {
            throw NeedsSetup(friendlyAuth(e))
        }
        if (!result.hasResolution()) return result.accessToken ?: throw IOException("Google didn't give access to Drive.")
        val launcher = consentLauncher ?: throw IOException("Open the app screen and try again.")
        val wait = CompletableDeferred<Intent?>()
        pendingConsent = wait
        withContext(Dispatchers.Main) {
            launcher(IntentSenderRequest.Builder(result.pendingIntent!!.intentSender).build())
        }
        val data = wait.await() ?: throw IOException("Drive access was not allowed.")
        val granted = try {
            client.getAuthorizationResultFromIntent(data)
        } catch (e: Exception) {
            throw NeedsSetup(friendlyAuth(e))
        }
        return granted.accessToken ?: throw IOException("Drive access was not allowed.")
    }

    private fun friendlyAuth(e: Exception): String {
        val m = e.message.orEmpty()
        return when {
            m.contains("10:") || m.contains("DEVELOPER_ERROR", true) ->
                "Google Drive isn't connected to this app yet (Google Cloud setup step missing)."
            m.contains("16:") || m.contains("cancel", true) -> "Drive access was cancelled."
            m.contains("7:") || m.contains("network", true) -> "No internet connection."
            else -> "Couldn't sign in to Google Drive: ${m.ifBlank { "unknown error" }}"
        }
    }

    /** Uploads a file from the phone (picked file or photo) and returns it as an attachment. */
    suspend fun upload(activity: Activity, uri: Uri, nameOverride: String? = null, onProgress: (Int) -> Unit = {}): Attachment {
        val token = token(activity)
        return withContext(Dispatchers.IO) {
            val cr = activity.contentResolver
            var name = nameOverride
            var size = -1L
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    if (name == null) name = c.getString(0)
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
            val mime = cr.getType(uri)
                ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.orEmpty().substringAfterLast('.', "").lowercase())
                ?: "application/octet-stream"
            val fileName = name ?: "File ${System.currentTimeMillis()}"
            val folder = folder(token)

            // Resumable upload: works for big files too.
            val meta = JSONObject().put("name", fileName).put("mimeType", mime)
                .put("parents", org.json.JSONArray().put(folder))
            val start = (URL("$UPLOAD/files?uploadType=resumable&fields=id,name,mimeType,size,webViewLink").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("X-Upload-Content-Type", mime)
                if (size >= 0) setRequestProperty("X-Upload-Content-Length", size.toString())
            }
            start.outputStream.use { it.write(meta.toString().toByteArray()) }
            check(start, "start upload")
            val location = start.getHeaderField("Location") ?: throw IOException("Drive didn't accept the upload.")
            start.disconnect()

            val put = (URL(location).openConnection() as HttpURLConnection).apply {
                requestMethod = "PUT"
                doOutput = true
                setRequestProperty("Content-Type", mime)
                if (size >= 0) setFixedLengthStreamingMode(size) else setChunkedStreamingMode(256 * 1024)
            }
            cr.openInputStream(uri)?.use { input ->
                put.outputStream.use { out ->
                    val buf = ByteArray(64 * 1024)
                    var sent = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        sent += n
                        if (size > 0) onProgress((sent * 100 / size).toInt())
                    }
                }
            } ?: throw IOException("Couldn't read that file.")
            val body = check(put, "upload")
            put.disconnect()
            val o = JSONObject(body)
            Attachment(
                id = o.getString("id"),
                name = o.optString("name", fileName),
                mime = o.optString("mimeType", mime),
                size = o.optString("size").toLongOrNull() ?: size.coerceAtLeast(0),
                link = o.optString("webViewLink").ifEmpty { "https://drive.google.com/file/d/${o.getString("id")}/view" },
                addedAt = System.currentTimeMillis(),
            )
        }
    }

    /** Finds (or makes) the "To Do Manager Attachments" folder. An old "Task Manager Attachments" folder is reused and renamed. */
    private fun folder(token: String): String {
        folderId?.let { return it }
        findFolder(token, FOLDER_NAME)?.let { return it.also { folderId = it } }
        findFolder(token, OLD_FOLDER_NAME)?.let { old ->
            runCatching { renameFolder(token, old) }   // keep using it even if the rename fails
            return old.also { folderId = it }
        }
        val c = (URL("$API/files?fields=id").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }
        c.outputStream.use {
            it.write(JSONObject().put("name", FOLDER_NAME).put("mimeType", "application/vnd.google-apps.folder").toString().toByteArray())
        }
        val id = JSONObject(check(c, "make folder")).getString("id")
        c.disconnect()
        folderId = id
        return id
    }

    private fun findFolder(token: String, name: String): String? {
        val q = URLEncoder.encode("name = '$name' and mimeType = 'application/vnd.google-apps.folder' and trashed = false", "UTF-8")
        val files = JSONObject(get("$API/files?q=$q&fields=files(id)&spaces=drive", token)).optJSONArray("files")
        return if (files != null && files.length() > 0) files.getJSONObject(0).getString("id") else null
    }

    /** Renames the old attachments folder. HttpURLConnection can't send PATCH, so this uses Google's method override. */
    private fun renameFolder(token: String, id: String) {
        val c = (URL("$API/files/$id?fields=id").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("X-HTTP-Method-Override", "PATCH")
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }
        c.outputStream.use { it.write(JSONObject().put("name", FOLDER_NAME).toString().toByteArray()) }
        check(c, "rename folder")
        c.disconnect()
    }

    private fun get(url: String, token: String): String {
        val c = (URL(url).openConnection() as HttpURLConnection).apply { setRequestProperty("Authorization", "Bearer $token") }
        return check(c, "read Drive").also { c.disconnect() }
    }

    private fun check(c: HttpURLConnection, what: String): String {
        val code = c.responseCode
        if (code in 200..299) return c.inputStream.bufferedReader().use { it.readText() }
        val err = c.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
        throw when {
            code == 403 && err.contains("accessNotConfigured", true) || err.contains("has not been used", true) ->
                NeedsSetup("Google Drive API isn't turned on for this app yet (Google Cloud setup step missing).")
            code == 403 && err.contains("storageQuotaExceeded", true) -> IOException("Your Google Drive is full.")
            code == 401 -> IOException("Google sign-in expired. Try again.")
            else -> IOException("Couldn't $what (Drive error $code).")
        }
    }

    /** Opens the attachment: Google Drive app (or browser) shows Word, PDF, pictures, etc. */
    fun open(context: Context, a: Attachment) {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(a.link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(i)
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent.createChooser(i, a.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun icon(mime: String, name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when {
            mime.startsWith("image/") -> "🖼"
            mime == "application/pdf" || ext == "pdf" -> "📕"
            mime.contains("word") || ext in setOf("doc", "docx") -> "📘"
            mime.contains("sheet") || mime.contains("excel") || ext in setOf("xls", "xlsx", "csv") -> "📗"
            mime.startsWith("video/") -> "🎬"
            mime.startsWith("audio/") -> "🎵"
            ext == "eml" || mime == "message/rfc822" -> "✉"
            else -> "📄"
        }
    }

    fun sizeLabel(bytes: Long): String = when {
        bytes <= 0 -> ""
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format("%.1f MB", bytes / 1048576.0)
    }
}
