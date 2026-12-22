package com.eternal.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val role: String,
    val content: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "memories")
data class MemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val content: String,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "relationship")
data class RelationshipEntity(
    @PrimaryKey val id: Int = 1,
    val trust: Int = 0,
    val closeness: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface EternalDao {
    @Query("SELECT * FROM messages ORDER BY createdAt ASC")
    fun observeMessages(): Flow<List<MessageEntity>>

    @Insert
    suspend fun insertMessage(message: MessageEntity)

    @Query("SELECT * FROM messages ORDER BY createdAt DESC LIMIT 30")
    suspend fun recentMessages(): List<MessageEntity>

    @Query("DELETE FROM messages")
    suspend fun clearMessages()

    @Query("SELECT * FROM memories ORDER BY updatedAt DESC")
    fun observeMemories(): Flow<List<MemoryEntity>>

    @Query("SELECT * FROM memories ORDER BY updatedAt DESC")
    suspend fun getMemories(): List<MemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemory(memory: MemoryEntity)

    @Update
    suspend fun updateMemory(memory: MemoryEntity)

    @Query("DELETE FROM memories WHERE id = :memoryId")
    suspend fun deleteMemory(memoryId: Long)

    @Query("SELECT * FROM relationship WHERE id = 1")
    suspend fun getRelationship(): RelationshipEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveRelationship(relationship: RelationshipEntity)
}

@Database(
    entities = [MessageEntity::class, MemoryEntity::class, RelationshipEntity::class],
    version = 1,
    exportSchema = false
)
abstract class EternalDatabase : RoomDatabase() {
    abstract fun dao(): EternalDao

    companion object {
        @Volatile private var INSTANCE: EternalDatabase? = null

        fun get(context: Context): EternalDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    EternalDatabase::class.java,
                    "eternal_v03.db"
                ).build().also { INSTANCE = it }
            }
    }
}
