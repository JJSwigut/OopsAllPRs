package com.jjswigut.oopsallprs

import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.jjswigut.oopsallprs.ui.ai.AiWorkoutFiles
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AndroidAiWorkoutFiles(private val activity: ComponentActivity) : AiWorkoutFiles {
    private var pending: CompletableDeferred<Uri?>? = null
    private val picker = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val request = pending
        pending = null
        request?.complete(uri)
    }

    override suspend fun share(markdown: String) {
        val id = withContext(Dispatchers.IO) {
            val directory = File(activity.cacheDir, "ai-workout")
            check(directory.isDirectory || directory.mkdirs()) { "Cannot prepare workout file" }
            val cutoff = System.currentTimeMillis() - 24L * 60 * 60 * 1000
            directory.listFiles()?.forEach { file ->
                if (file.isFile && file.lastModified() < cutoff) file.delete()
            }
            val id = UUID.randomUUID().toString()
            File(directory, "$id.md").writeText(markdown, Charsets.UTF_8)
            id
        }
        withContext(Dispatchers.Main) {
            val uri = Uri.Builder().scheme("content")
                .authority("${activity.packageName}.aiworkoutfiles").appendPath(id).build()
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/markdown"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri("Workout prompt", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(Intent.createChooser(send, "Share workout prompt"))
        }
    }

    override suspend fun pick(): String? = withContext(Dispatchers.Main) {
        check(pending == null) { "A file picker is already open" }
        val request = CompletableDeferred<Uri?>()
        pending = request
        try {
            picker.launch(arrayOf("application/json", "text/plain"))
        } catch (error: Exception) {
            pending = null
            throw error
        }
        // Keep the request registered until the picker returns even if the caller is cancelled.
        val uri = request.await() ?: return@withContext null
        withContext(Dispatchers.IO) {
            val resolver = activity.contentResolver
            val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                if (!it.moveToFirst()) null else {
                    val sizeIndex = it.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIndex >= 0 && !it.isNull(sizeIndex)) {
                        require(it.getLong(sizeIndex) <= AiWorkoutFiles.MAX_BYTES) { "Workout file exceeds 128 KiB" }
                    }
                    val nameIndex = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0) it.getString(nameIndex) else null
                }
            }
            require(name != null && (name.endsWith(".json", true) || name.endsWith(".txt", true))) {
                "Choose a .json or .txt file"
            }
            val bytes = resolver.openInputStream(uri)?.use { stream ->
                val buffer = ByteArray(AiWorkoutFiles.MAX_BYTES + 1)
                var count = 0
                while (count < buffer.size) {
                    val read = stream.read(buffer, count, buffer.size - count)
                    if (read < 0) break
                    if (read == 0) throw IllegalStateException("Unable to read workout file")
                    count += read
                }
                require(count <= AiWorkoutFiles.MAX_BYTES) { "Workout file exceeds 128 KiB" }
                buffer.copyOf(count)
            } ?: error("Cannot open workout file")
            bytes.decodeToString(throwOnInvalidSequence = true)
        }
    }
}

/** Read-only access to generated workout attachments, granted individually by the share intent. */
class AiWorkoutFileProvider : ContentProvider() {
    override fun onCreate() = true
    private fun file(uri: Uri): File {
        val id = uri.pathSegments.singleOrNull() ?: throw IllegalArgumentException("Invalid attachment")
        require(runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false))
        return File(requireNotNull(context).cacheDir, "ai-workout/$id.md")
    }
    override fun getType(uri: Uri) = "text/markdown"
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        require(mode == "r")
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val file = file(uri)
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columns).apply {
            addRow(columns.map { column ->
                when (column) {
                    OpenableColumns.DISPLAY_NAME -> "workout-prompt.md"
                    OpenableColumns.SIZE -> file.length()
                    else -> null
                }
            })
        }
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
}
