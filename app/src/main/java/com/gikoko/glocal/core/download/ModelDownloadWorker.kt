package com.gikoko.glocal.core.download

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.gikoko.glocal.GlocalApplication
import com.gikoko.glocal.MainActivity
import com.gikoko.glocal.R
import com.gikoko.glocal.core.database.DownloadStatus
import com.gikoko.glocal.core.database.ModelEntity
import com.gikoko.glocal.core.model.GgufInspector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Downloads one GGUF file into the app's private models directory.
 *
 * Resume: the partial file is kept as `.<id>.part`. On start we send `Range: bytes=<size>-`;
 * if the server answers 206 we append, otherwise we start over. Cancelling the work keeps the
 * partial file so the next attempt can resume.
 *
 * Verification: optional SHA-256 (if the user supplied one) and a GGUF header/metadata parse
 * before the file is registered in the model library.
 */
class ModelDownloadWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    private val dao = (appContext as GlocalApplication).database.dao()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val downloadId = inputData.getString(KEY_ID) ?: return@withContext Result.failure()
        val rawUrl = inputData.getString(KEY_URL) ?: return@withContext fail(downloadId, "Missing URL")
        val fileName = sanitize(inputData.getString(KEY_FILE_NAME) ?: "model.gguf")
        val expectedHash = inputData.getString(KEY_SHA256)?.trim()?.lowercase()?.ifBlank { null }
        if (!fileName.lowercase().endsWith(".gguf")) return@withContext fail(downloadId, "URL must point to a .gguf file")
        if (!rawUrl.startsWith("https://")) return@withContext fail(downloadId, "Only https:// URLs are allowed")

        val modelDirectory = File(applicationContext.filesDir, "models").apply { mkdirs() }
        val part = File(modelDirectory, ".$downloadId.part")
        val target = File(modelDirectory, "${downloadId.take(8)}-$fileName")

        var connection: HttpURLConnection? = null
        try {
            dao.updateDownloadStatus(downloadId, DownloadStatus.CONNECTING)
            setForeground(foreground(downloadId, fileName, part.length(), -1, "Connecting…"))

            var downloaded = part.length()
            connection = open(rawUrl, downloaded)
            var response = connection.responseCode

            // Some hosts (Hugging Face CDN) redirect; HttpURLConnection drops the Range header on a
            // cross-host redirect, so follow one hop manually and retry with Range.
            if (response in 301..308) {
                val location = connection.getHeaderField("Location") ?: return@withContext fail(downloadId, "Redirect without Location")
                connection.disconnect()
                connection = open(URL(URL(rawUrl), location).toString(), downloaded)
                response = connection.responseCode
            }
            if (response == 416 && downloaded > 0) {
                // Range not satisfiable: partial file is already complete or corrupt. Start over.
                connection.disconnect()
                part.delete()
                downloaded = 0
                connection = open(rawUrl, 0)
                response = connection.responseCode
            }
            if (response !in 200..299) return@withContext fail(downloadId, "Server returned HTTP $response")

            val append = response == HttpURLConnection.HTTP_PARTIAL && downloaded > 0
            if (!append) {
                part.delete()
                downloaded = 0
            }
            val bodyLength = connection.contentLengthLong
            val total = if (bodyLength >= 0) downloaded + bodyLength else -1L
            dao.updateDownloadProgress(downloadId, downloaded, total, DownloadStatus.DOWNLOADING)

            var lastUpdate = 0L
            connection.inputStream.use { input ->
                FileOutputStream(part, append).buffered(1024 * 1024).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        if (isStopped) throw CancellationException("Download cancelled")
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        val now = System.currentTimeMillis()
                        if (now - lastUpdate >= 750) {
                            dao.updateDownloadProgress(downloadId, downloaded, total, DownloadStatus.DOWNLOADING)
                            setProgress(workDataOf(KEY_BYTES to downloaded, KEY_TOTAL to total))
                            setForeground(foreground(downloadId, fileName, downloaded, total))
                            lastUpdate = now
                        }
                    }
                }
            }
            connection.disconnect()
            connection = null

            if (total > 0 && downloaded != total) {
                return@withContext fail(downloadId, "Connection closed early (${downloaded}/${total} bytes). Tap Resume.")
            }

            dao.updateDownloadProgress(downloadId, downloaded, total, DownloadStatus.VERIFYING)
            setForeground(foreground(downloadId, fileName, downloaded, downloaded, "Verifying GGUF…"))

            val actualHash = sha256(part)
            if (expectedHash != null && actualHash != expectedHash) {
                part.delete()
                return@withContext fail(downloadId, "SHA-256 mismatch: file deleted")
            }
            val info = GgufInspector.inspect(part)
            if (!info.valid) {
                part.delete()
                return@withContext fail(downloadId, info.warning ?: "Invalid GGUF file")
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            dao.upsertModel(
                ModelEntity(
                    uri = "download:$downloadId",
                    displayName = info.modelName ?: fileName,
                    localPath = target.absolutePath,
                    sizeBytes = target.length(),
                    architecture = info.architecture,
                    quantization = info.quantization,
                    contextLength = info.contextLength,
                    ggufVersion = info.version,
                    tensorCount = info.tensorCount,
                    metadataCount = info.metadataCount,
                    sourceUrl = rawUrl,
                    sha256 = actualHash
                )
            )
            dao.updateDownloadProgress(downloadId, target.length(), target.length(), DownloadStatus.COMPLETED)
            dao.updateDownloadStatus(downloadId, DownloadStatus.COMPLETED, localPath = target.absolutePath)
            Result.success(workDataOf(KEY_PATH to target.absolutePath, KEY_SHA256 to actualHash))
        } catch (cancelled: CancellationException) {
            dao.updateDownloadStatus(downloadId, DownloadStatus.CANCELLED, "Paused. Partial file kept for resume.")
            throw cancelled
        } catch (error: Throwable) {
            fail(downloadId, error.message ?: error.javaClass.simpleName)
        } finally {
            connection?.disconnect()
        }
    }

    private fun open(url: String, from: Long): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = false
            requestMethod = "GET"
            setRequestProperty("User-Agent", "G-LOCAL-Android/0.2")
            setRequestProperty("Accept-Encoding", "identity")
            if (from > 0) setRequestProperty("Range", "bytes=$from-")
            connect()
        }

    private suspend fun fail(id: String, message: String): Result {
        dao.updateDownloadStatus(id, DownloadStatus.FAILED, message.take(300))
        return Result.failure(workDataOf(KEY_ERROR to message.take(300)))
    }

    private fun foreground(id: String, name: String, bytes: Long, total: Long, text: String? = null): ForegroundInfo {
        val openApp = PendingIntent.getActivity(
            applicationContext,
            0,
            Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancel = WorkManager.getInstance(applicationContext).createCancelPendingIntent(this.id)
        val percent = if (total > 0) ((bytes * 100 / total).coerceIn(0, 100)).toInt() else 0
        val notification: Notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(name)
            .setContentText(text ?: if (total > 0) "$percent% • ${formatBytes(bytes)} / ${formatBytes(total)}" else formatBytes(bytes))
            .setContentIntent(openApp)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, percent, total <= 0)
            .addAction(0, "Pause", cancel)
            .build()
        return ForegroundInfo(NOTIFICATION_BASE + (id.hashCode() and 0x0fffffff), notification)
    }

    private fun sanitize(value: String): String = value.substringBefore('?').substringAfterLast('/')
        .replace(Regex("[^A-Za-z0-9._-]"), "_").take(180).ifBlank { "model.gguf" }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val CHANNEL_ID = "model_downloads"
        const val KEY_ID = "download_id"
        const val KEY_URL = "url"
        const val KEY_FILE_NAME = "file_name"
        const val KEY_SHA256 = "sha256"
        const val KEY_BYTES = "bytes"
        const val KEY_TOTAL = "total"
        const val KEY_PATH = "path"
        const val KEY_ERROR = "error"
        private const val NOTIFICATION_BASE = 10_000

        fun formatBytes(value: Long): String = when {
            value >= 1024L * 1024 * 1024 -> "%.2f GB".format(value / (1024f * 1024 * 1024))
            value >= 1024L * 1024 -> "%.1f MB".format(value / (1024f * 1024))
            value >= 0 -> "${value / 1024} KB"
            else -> "?"
        }
    }
}
