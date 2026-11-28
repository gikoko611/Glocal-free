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
    @Query("SELECT * FROM messages WHERE conversationId = :id ORDER BY createdAt")
    fun messages(id: Long): Flow<List<MessageEntity>>
    @Query("DELETE FROM conversations WHERE id = :id") suspend fun deleteConversation(id: Long)
    @Query("DELETE FROM conversations") suspend fun clearHistory()
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertModel(value: ModelEntity)
    @Query("SELECT * FROM models ORDER BY importedAt DESC")
    fun models(): Flow<List<ModelEntity>>
    @Query("SELECT * FROM models ORDER BY importedAt DESC")
    suspend fun modelSnapshot(): List<ModelEntity>
}
