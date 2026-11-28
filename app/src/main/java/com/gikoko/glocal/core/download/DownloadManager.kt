package com.gikoko.glocal.core.download

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.gikoko.glocal.core.database.DownloadEntity
import com.gikoko.glocal.core.database.DownloadStatus
import com.gikoko.glocal.core.database.GlocalDao
import java.io.File
import java.security.MessageDigest

/** Starts, resumes, pauses and removes GGUF downloads. All state lives in Room; WorkManager does the transfer. */
class DownloadManager(private val context: Context, private val dao: GlocalDao) {
    private val workManager get() = WorkManager.getInstance(context)

    /** Accepts a direct .gguf URL or a Hugging Face blob/tree URL and normalises it to a resolve URL. */
    fun normalizeUrl(input: String): String? {
        val trimmed = input.trim()
        if (!trimmed.startsWith("https://")) return null
        val hf = Regex("^https://huggingface\\.co/([^/]+)/([^/]+)/(?:blob|resolve)/([^/]+)/(.+?)(\\?.*)?$").find(trimmed)
        if (hf != null) {
            val (owner, repo, revision, path) = hf.destructured
            return "https://huggingface.co/$owner/$repo/resolve/$revision/$path?download=true"
        }
        return if (trimmed.substringBefore('?').lowercase().endsWith(".gguf")) trimmed else null
    }

    fun fileNameFor(url: String): String = url.substringBefore('?').substringAfterLast('/').ifBlank { "model.gguf" }

    suspend fun enqueue(url: String, sha256: String? = null): String {
        val id = stableId(url)
        val existing = dao.download(id)
        val fileName = fileNameFor(url)
        if (existing == null) {
            dao.upsertDownload(DownloadEntity(id = id, url = url, fileName = fileName, expectedSha256 = sha256?.ifBlank { null }))
        } else {
            dao.updateDownloadStatus(id, DownloadStatus.QUEUED)
        }
        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setInputData(
                workDataOf(
                    ModelDownloadWorker.KEY_ID to id,
                    ModelDownloadWorker.KEY_URL to url,
                    ModelDownloadWorker.KEY_FILE_NAME to fileName,
                    ModelDownloadWorker.KEY_SHA256 to (sha256 ?: existing?.expectedSha256)
                )
            )
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag(TAG)
            .build()
        workManager.enqueueUniqueWork(workName(id), ExistingWorkPolicy.KEEP, request)
        return id
    }

    fun pause(id: String) {
        workManager.cancelUniqueWork(workName(id))
    }

    suspend fun remove(entry: DownloadEntity) {
        workManager.cancelUniqueWork(workName(entry.id))
        File(File(context.filesDir, "models"), ".${entry.id}.part").delete()
        dao.deleteDownload(entry.id)
    }

    fun partialBytes(id: String): Long = File(File(context.filesDir, "models"), ".$id.part").length()

    private fun workName(id: String) = "gguf-download-$id"

    private fun stableId(url: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(url.substringBefore('?').toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    companion object { const val TAG = "gguf-download" }
}
