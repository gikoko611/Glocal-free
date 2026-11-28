package com.gikoko.glocal.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "messages",
    foreignKeys = [ForeignKey(entity = ConversationEntity::class, parentColumns = ["id"], childColumns = ["conversationId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("conversationId")]
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    val role: String,
    val content: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "models")
data class ModelEntity(
    @PrimaryKey val uri: String,
    val displayName: String,
    val localPath: String,
    val sizeBytes: Long,
    val favorite: Boolean = false,
    val importedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "'unknown'") val architecture: String = "unknown",
    @ColumnInfo(defaultValue = "'unknown'") val quantization: String = "unknown",
    @ColumnInfo(defaultValue = "0") val contextLength: Long = 0,
    @ColumnInfo(defaultValue = "0") val ggufVersion: Int = 0,
    @ColumnInfo(defaultValue = "0") val tensorCount: Long = 0,
    @ColumnInfo(defaultValue = "0") val metadataCount: Long = 0,
    val sourceUrl: String? = null,
    val sha256: String? = null
)

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val id: String,
    val url: String,
    val fileName: String,
    val expectedSha256: String? = null,
    val bytesDownloaded: Long = 0,
    val totalBytes: Long = -1,
    val status: String = DownloadStatus.QUEUED,
    val error: String? = null,
    val localPath: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

object DownloadStatus {
    const val QUEUED = "QUEUED"
    const val CONNECTING = "CONNECTING"
    const val DOWNLOADING = "DOWNLOADING"
    const val VERIFYING = "VERIFYING"
    const val COMPLETED = "COMPLETED"
    const val FAILED = "FAILED"
    const val CANCELLED = "CANCELLED"
}

@Entity(tableName = "model_profiles")
data class ModelProfileEntity(
    @PrimaryKey val id: String,
    val name: String,
    val contextSize: Int,
    val threads: Int,
    val maxTokens: Int,
    val temperature: Float,
    val topK: Int,
    val topP: Float,
    val repeatPenalty: Float
)
