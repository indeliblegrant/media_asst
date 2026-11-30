package com.pulpit.scripture.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "bookmarks", indices = [Index(value = ["book", "chapter", "verse"], unique = true)])
data class Bookmark(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val book: Int,
    val chapter: Int,
    val verse: Int,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<Bookmark>>

    @Query("SELECT * FROM bookmarks WHERE book=:book AND chapter=:chapter")
    fun observeChapter(book: Int, chapter: Int): Flow<List<Bookmark>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(b: Bookmark)

    @Query("DELETE FROM bookmarks WHERE book=:book AND chapter=:chapter AND verse=:verse")
    suspend fun delete(book: Int, chapter: Int, verse: Int)
}

@Database(entities = [Bookmark::class], version = 1, exportSchema = false)
abstract class UserDb : RoomDatabase() {
    abstract fun bookmarks(): BookmarkDao

    companion object {
        @Volatile private var instance: UserDb? = null
        fun get(context: Context): UserDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, UserDb::class.java, "user.db").build().also { instance = it }
        }
    }
}
