package com.gikoko.glocal.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [ConversationEntity::class, MessageEntity::class, ModelEntity::class], version = 1, exportSchema = false)
abstract class GlocalDatabase : RoomDatabase() {
    abstract fun dao(): GlocalDao
    companion object {
        fun create(context: Context): GlocalDatabase = Room.databaseBuilder(context, GlocalDatabase::class.java, "glocal.db").fallbackToDestructiveMigration().build()
    }
}
