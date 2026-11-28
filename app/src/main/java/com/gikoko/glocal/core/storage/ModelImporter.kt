package com.gikoko.glocal.core.storage

import android.content.Context
import android.net.Uri
import com.gikoko.glocal.core.database.ModelEntity
import com.gikoko.glocal.core.model.GgufInspector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class ModelImporter(private val context: Context) {
    suspend fun import(uri: Uri): Pair<ModelEntity, String?> = withContext(Dispatchers.IO) {
        val name = queryName(uri).ifBlank { "model.gguf" }
        require(name.lowercase().endsWith(".gguf")) { "Select a .gguf model" }
        val directory = File(context.filesDir, "models").apply { mkdirs() }
        val target = File(directory, name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Cannot open selected model" }
            target.outputStream().use { output -> input.copyTo(output, 1024 * 1024) }
        }
        val info = GgufInspector.inspect(target)
        if (!info.valid) { target.delete(); error(info.warning ?: "Invalid GGUF") }
        val warning = when {
            target.length() > 1_800_000_000L -> "Large model: Redmi 9A may run out of memory"
            target.length() > 1_200_000_000L -> "Use ECO mode and 1024-token context"
            else -> info.warning
        }
        ModelEntity(uri.toString(), name, target.absolutePath, target.length()) to warning
    }

    private fun queryName(uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) return cursor.getString(0) ?: ""
        }
        return uri.lastPathSegment ?: ""
    }
}
