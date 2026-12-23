package com.example.semanticreader.service

import androidx.room.*

@Entity(tableName = "chunks_fts")
@Fts4
data class FtsChunk(
    @PrimaryKey @ColumnInfo(name = "rowid") val rowid: Long,
    val text: String
)

@Dao
interface FtsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(chunk: FtsChunk)

    @Query("SELECT rowid, 1.0 as score FROM chunks_fts WHERE chunks_fts MATCH :query LIMIT :limit")
    suspend fun search(query: String, limit: Int): List<FtsResult>

    @Query("DELETE FROM chunks_fts WHERE rowid IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)
}

data class FtsResult(
    val rowid: Long,
    val score: Float
)

@Database(entities = [FtsChunk::class], version = 3)
abstract class AppDatabase : RoomDatabase() {
    abstract fun ftsDao(): FtsDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: android.content.Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "semantic_reader_db"
                ).fallbackToDestructiveMigration()
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
