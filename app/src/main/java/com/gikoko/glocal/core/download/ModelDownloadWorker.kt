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
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class ModelDownloadWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    private val dao = (appContext as GlocalApplication).database.dao()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val downloadId = inputData.getString(KEY_ID) ?: return@withContext Result.failure()
        val rawUrl = inputData.getString(KEY_URL) ?: return@withContext fail(downloadId, "Missing URL")
        val fileName = sanitize(inputData.getString(KEY_FILE_NAME) ?: "model.gguf")
        val expectedHash = inputData.getString(KEY_SHA256)?.trim()?.lowercase()?.ifBlank { null }
        if (!fileName.lowercase().endsWith(".gguf")) return@withContext fail(downloadId, "URL must point to a .gguf file")
        val modelDirectory = File(applicationContext.filesDir, "models").apply { mkdirs() }
        val part = File(modelDirectory, ".$downloadId.part")
        val target = File(modelDirectory, "${downloadId.take(8)}-$fileName")

        try {
            dao.updateDownloadStatus(downloadId, DownloadStatus.CONNECTING)
            setForeground(foreground(downloadId, fileName, part.length(), -1))
            val connection = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", "G-LOCAL-Android/0.2")
                if (part.length() > 0) setRequestProperty("Range", "bytes=${part.length()}-")
            }
            connection.connect()
            val response = connection.responseCode
            if (response !in 200..299) {
                connection.disconnect()
                return@withContext fail(downloadId, "Server returned HTTP $response")
            }
            val resumeAccepted = response == HttpURLConnection.HTTP_PARTIAL && part.length() > 0
            if (!resumeAccepted && part.exists()) part.delete()
            var downloaded = if (resumeAccepted) part.length() else 0L
            val responseLength = connection.contentLengthLong
            val total = if (responseLength >= 0) downloaded + responseLength else -1L
            dao.updateDownloadProgress(downloadId, downloaded, total, DownloadStatus.DOWNLOADING)

            connection.inputStream.use { input ->
                part.outputStream().buffered(1024 * 1024).use { freshOutput ->
                    val output = if (resumeAccepted) part.outputStream().buffered(1024 * 1024) else freshOutput
                    if (resumeAccepted) {
                        freshOutput.close()
                        part.outputStream().close()
                    }
                }
            }
            // Re-open explicitly with append semantics; the small block above only establishes/truncates a fresh file.
            connection.disconnect()

            val transfer = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "G-LOCAL-Android/0.2")
                if (downloaded > 0) setRequestProperty("Range", "bytes=$downloaded-")
            }
            transfer.connect()
            val secondResponse = transfer.responseCode
            val append = secondResponse == HttpURLConnection.HTTP_PARTIAL && downloaded > 0
            if (!append && downloaded > 0) {
                downloaded = 0
                part.delete()
            }
            var lastUpdate = 0L
            transfer.inputStream.use { input ->
                part.outputStream(append = append).buffered(1024 * 1024).use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        if (isStopped) throw CancellationException("Download cancelled")
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        val now = System.currentTimeMillis()
                        if (now - lastUpdate >= 750) {
                            dao.updateDownloadProgress(downloadId, downloaded, total, DownloadStatus.DOWNLOADING)
                            setProgress(workDataOf("bytes" to downloaded, "total" to total))
                            setForeground(foreground(downloadId, fileName, downloaded, total))
                            lastUpdate = now
                        }
                    }
                }
            }
            transfer.disconnect()
            dao.updateDownloadProgress(downloadId, downloaded, total, DownloadStatus.VERIFYING)
            setForeground(foreground(downloadId, fileName, downloaded, downloaded, "Verifying GGUF…"))

            val actualHash = sha256(part)
            if (expectedHash != null && actualHash != expectedHash) {
                part.delete()
                return@withContext fail(downloadId, "SHA-256 mismatch")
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
            setForeground(foreground(downloadId, fileName, target.length(), target.length(), "Download complete"))
            Result.success(workDataOf("path" to target.absolutePath, "sha256" to actualHash))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            fail(downloadId, error.message ?: "Download failed")
        }
    }

    private suspend fun fail(id: String, message: String): Result {
        dao.updateDownloadStatus(id, DownloadStatus.FAILED, message.take(300))
        return Result.failure(workDataOf("error" to message.take(300)))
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
            .setOngoing(text != "Download complete")
            .setProgress(100, percent, total <= 0)
            .addAction(0, "Cancel", cancel)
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

    private fun formatBytes(value: Long): String = when {
        value >= 1024L * 1024 * 1024 -> "%.2f GB".format(value / (1024f * 1024 * 1024))
        value >= 1024L * 1024 -> "%.1f MB".format(value / (1024f * 1024))
        else -> "${value / 1024} KB"
    }

    companion object {
        const val CHANNEL_ID = "model_downloads"
        const val KEY_ID = "download_id"
        const val KEY_URL = "url"
        const val KEY_FILE_NAME = "file_name"
        const val KEY_SHA256 = "sha256"
        private const val NOTIFICATION_BASE = 10_000
    }
}
