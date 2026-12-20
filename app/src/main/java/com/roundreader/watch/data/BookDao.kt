package com.roundreader.watch.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM books ORDER BY lastReadTimestamp DESC, addedTimestamp DESC")
    fun observeAllBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books ORDER BY lastReadTimestamp DESC, addedTimestamp DESC")
    suspend fun getAllBooksOnce(): List<BookEntity>

    @Query("SELECT * FROM books WHERE id = :bookId LIMIT 1")
    suspend fun getBookById(bookId: Long): BookEntity?

    @Query("SELECT * FROM books WHERE filePath = :filePath LIMIT 1")
    suspend fun getBookByPath(filePath: String): BookEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(book: BookEntity): Long

    @Query(
        """
        UPDATE books 
        SET currentChapterIndex = :chapterIndex, 
            scrollItemIndex = :itemIndex, 
            scrollItemOffset = :itemOffset, 
            lastReadTimestamp = :timestamp 
        WHERE id = :bookId
        """
    )
    suspend fun updateProgress(
        bookId: Long,
        chapterIndex: Int,
        itemIndex: Int,
        itemOffset: Int,
        timestamp: Long = System.currentTimeMillis()
    )

    @Delete
    suspend fun deleteBook(book: BookEntity)
}
