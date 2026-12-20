package com.roundreader.watch.data

import android.content.Context
import android.net.Uri
import com.roundreader.watch.epub.EpubChapterContent
import com.roundreader.watch.epub.EpubMetadata
import com.roundreader.watch.epub.EpubParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class BookRepository(
    private val context: Context,
    private val bookDao: BookDao
) {
    private val epubsRootDir: File
        get() = File(context.filesDir, "epubs").apply { mkdirs() }

    private val coversDir: File
        get() = File(context.filesDir, "covers").apply { mkdirs() }

    fun observeAllBooks(): Flow<List<BookEntity>> = bookDao.observeAllBooks()

    suspend fun getBookById(bookId: Long): BookEntity? = bookDao.getBookById(bookId)

    suspend fun importFromUri(uri: Uri, folderName: String = "Books"): Result<BookEntity> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeFolder = sanitizeFolderName(folderName)
                val targetDir = File(epubsRootDir, safeFolder).apply { mkdirs() }
                val fileName = resolveDisplayName(uri) ?: "book_${UUID.randomUUID().toString().take(8)}.epub"
                val finalName = if (fileName.endsWith(".epub", ignoreCase = true)) fileName else "$fileName.epub"
                val destFile = File(targetDir, finalName)

                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output)
                    }
                } ?: error("无法读取所选文件")

                importLocalFile(destFile, safeFolder).getOrThrow()
            }
        }

    suspend fun importPickedFile(sourceFile: File, folderName: String = "Books"): Result<BookEntity> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (destFile, safeFolder) = resolveUploadTargetFile(sourceFile.name, folderName)
                if (sourceFile.absolutePath != destFile.absolutePath) {
                    sourceFile.copyTo(destFile, overwrite = true)
                }
                importLocalFile(destFile, safeFolder).getOrThrow()
            }
        }

    suspend fun importLocalFile(file: File, folderName: String = "Books"): Result<BookEntity> =
        withContext(Dispatchers.IO) {
            runCatching {
                val metadata = EpubParser.parseMetadata(file)
                val existing = bookDao.getBookByPath(file.absolutePath)

                val coverPath = metadata.coverBytes?.let { bytes ->
                    val coverFile = File(coversDir, "${file.nameWithoutExtension}_${file.length()}.jpg")
                    coverFile.writeBytes(bytes)
                    coverFile.absolutePath
                } ?: existing?.coverPath

                val entity = if (existing != null) {
                    existing.copy(
                        title = metadata.title,
                        author = metadata.author,
                        coverPath = coverPath,
                        folderName = folderName,
                        totalChapters = metadata.spineHrefs.size.coerceAtLeast(1),
                        lastReadTimestamp = System.currentTimeMillis()
                    )
                } else {
                    BookEntity(
                        title = metadata.title,
                        author = metadata.author,
                        filePath = file.absolutePath,
                        coverPath = coverPath,
                        folderName = folderName,
                        totalChapters = metadata.spineHrefs.size.coerceAtLeast(1)
                    )
                }
                val id = bookDao.insertOrUpdate(entity)
                entity.copy(id = if (existing != null) existing.id else id)
            }
        }

    suspend fun loadBookMetadata(filePath: String): EpubMetadata = withContext(Dispatchers.IO) {
        EpubParser.parseMetadata(File(filePath))
    }

    suspend fun loadChapter(
        filePath: String,
        chapterIndex: Int,
        spineHrefs: List<String>,
        fallbackTitle: String
    ): EpubChapterContent = withContext(Dispatchers.IO) {
        EpubParser.loadChapter(File(filePath), chapterIndex, spineHrefs, fallbackTitle)
    }

    suspend fun saveProgress(bookId: Long, chapterIndex: Int, itemIndex: Int, itemOffset: Int) {
        withContext(Dispatchers.IO) {
            bookDao.updateProgress(
                bookId = bookId,
                chapterIndex = chapterIndex,
                itemIndex = itemIndex,
                itemOffset = itemOffset,
                timestamp = System.currentTimeMillis()
            )
        }
    }

    suspend fun deleteBook(book: BookEntity) {
        withContext(Dispatchers.IO) {
            runCatching { File(book.filePath).delete() }
            book.coverPath?.let { runCatching { File(it).delete() } }
            bookDao.deleteBook(book)
        }
    }

    fun resolveUploadTargetFile(fileName: String, folderName: String): Pair<File, String> {
        val safeFolder = sanitizeFolderName(folderName)
        val targetDir = File(epubsRootDir, safeFolder).apply { mkdirs() }
        val cleanName = fileName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[<>:\"/\\\\|?*]"), "_")
            .ifBlank { "book_${System.currentTimeMillis()}.epub" }
        val finalName = if (cleanName.endsWith(".epub", ignoreCase = true)) cleanName else "$cleanName.epub"
        return File(targetDir, finalName) to safeFolder
    }

    private fun sanitizeFolderName(raw: String): String {
        return raw.trim()
            .replace(Regex("[<>:\"/\\\\|?*]"), "_")
            .trim('.')
            .ifBlank { "Books" }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && cursor.moveToFirst()) cursor.getString(nameIndex) else null
            }
        }.getOrNull()
    }
}
