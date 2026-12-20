package com.roundreader.watch.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "books",
    indices = [Index(value = ["filePath"], unique = true)]
)
data class BookEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val title: String,
    val author: String,
    val filePath: String,
    val coverPath: String? = null,
    val folderName: String = "Books",
    val totalChapters: Int = 1,
    val currentChapterIndex: Int = 0,
    val scrollItemIndex: Int = 0,
    val scrollItemOffset: Int = 0,
    val lastReadTimestamp: Long = System.currentTimeMillis(),
    val addedTimestamp: Long = System.currentTimeMillis()
) {
    val progressPercent: Int
        get() {
            if (totalChapters <= 0) return 0
            return (((currentChapterIndex + 1).toFloat() / totalChapters.toFloat()) * 100f)
                .toInt()
                .coerceIn(0, 100)
        }
}
