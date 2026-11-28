package com.gikoko.glocal.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface GlocalDao {
    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    fun conversations(): Flow<List<ConversationEntity>>
    @Insert suspend fun insertConversation(value: ConversationEntity): Long
    @Insert suspend fun insertMessage(value: MessageEntity): Long
    @Query("UPDATE conversations SET updatedAt = :updatedAt WHERE id = :id")
    suspend fun touchConversation(id: Long, updatedAt: Long = System.currentTimeMillis())
    @Query("SELECT * FROM messages WHERE conversationId = :id ORDER BY createdAt, id")
    fun messages(id: Long): Flow<List<MessageEntity>>
    @Query("DELETE FROM conversations WHERE id = :id") suspend fun deleteConversation(id: Long)
    @Query("DELETE FROM conversations") suspend fun clearHistory()

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertModel(value: ModelEntity)
    @Query("SELECT * FROM models ORDER BY favorite DESC, importedAt DESC")
    fun models(): Flow<List<ModelEntity>>
    @Query("SELECT * FROM models ORDER BY favorite DESC, importedAt DESC")
    suspend fun modelSnapshot(): List<ModelEntity>
    @Query("UPDATE models SET favorite = NOT favorite WHERE uri = :uri")
    suspend fun toggleFavorite(uri: String)
    @Query("DELETE FROM models WHERE uri = :uri")
    suspend fun deleteModel(uri: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertDownload(value: DownloadEntity)
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun downloads(): Flow<List<DownloadEntity>>
    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun download(id: String): DownloadEntity?
    @Query("UPDATE downloads SET bytesDownloaded=:bytes, totalBytes=:total, status=:status, error=NULL, updatedAt=:updatedAt WHERE id=:id")
    suspend fun updateDownloadProgress(id: String, bytes: Long, total: Long, status: String, updatedAt: Long = System.currentTimeMillis())
    @Query("UPDATE downloads SET status=:status, error=:error, localPath=:localPath, updatedAt=:updatedAt WHERE id=:id")
    suspend fun updateDownloadStatus(id: String, status: String, error: String? = null, localPath: String? = null, updatedAt: Long = System.currentTimeMillis())
    @Query("DELETE FROM downloads WHERE id=:id")
    suspend fun deleteDownload(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertProfile(value: ModelProfileEntity)
    @Query("SELECT * FROM model_profiles ORDER BY name")
    fun profiles(): Flow<List<ModelProfileEntity>>
}
