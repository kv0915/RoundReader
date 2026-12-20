package com.roundreader.watch.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.roundreader.watch.epub.EpubChapterContent
import com.roundreader.watch.epub.EpubMetadata
import com.roundreader.watch.epub.EpubParser
import com.roundreader.watch.epub.TxtParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class DiscoveredEpub(
    val name: String,
    val file: File,
    val contentUri: Uri? = null
)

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
                val metadata = if (file.name.endsWith(".txt", ignoreCase = true)) {
                    TxtParser.parseMetadata(file)
                } else {
                    EpubParser.parseMetadata(file)
                }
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
        val file = File(filePath)
        if (file.name.endsWith(".txt", ignoreCase = true)) {
            TxtParser.parseMetadata(file)
        } else {
            EpubParser.parseMetadata(file)
        }
    }

    suspend fun loadChapter(
        filePath: String,
        chapterIndex: Int,
        spineHrefs: List<String>,
        fallbackTitle: String
    ): EpubChapterContent = withContext(Dispatchers.IO) {
        val file = File(filePath)
        if (file.name.endsWith(".txt", ignoreCase = true)) {
            TxtParser.loadChapter(file, chapterIndex, fallbackTitle)
        } else {
            EpubParser.loadChapter(file, chapterIndex, spineHrefs, fallbackTitle)
        }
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

    suspend fun deleteBook(book: BookEntity, preferences: ReaderPreferences? = null) {
        withContext(Dispatchers.IO) {
            // Only remove from bookshelf DB & exclude from auto-sync; never delete the user's source EPUB file
            preferences?.addExcludedPath(book.filePath)
            book.coverPath?.let { runCatching { File(it).delete() } }
            bookDao.deleteBook(book)
        }
    }

    suspend fun importDiscoveredEpub(
        item: DiscoveredEpub,
        preferences: ReaderPreferences? = null
    ): Result<BookEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val sourcePath = item.file.absolutePath
            preferences?.removeExcludedPath(sourcePath)
            if (item.file.exists() && item.file.canRead()) {
                importLocalFile(item.file, item.file.parentFile?.name ?: "Books").getOrThrow()
            } else if (item.contentUri != null) {
                importFromUri(item.contentUri, item.file.parentFile?.name ?: "Books").getOrThrow()
            } else {
                error("无法读取文件: ${item.name}")
            }
        }
    }

    suspend fun syncDefaultFolder(folderPath: String, preferences: ReaderPreferences) =
        withContext(Dispatchers.IO) {
            val dir = File(folderPath)
            if (!dir.exists() || !dir.isDirectory) return@withContext
            val excluded = preferences.getExcludedPaths()
            val existingPaths = bookDao.getAllBooksOnce().map { it.filePath }.toSet()
            val discovered = discoverEpubsInDirectory(dir)
            for (epub in discovered) {
                val path = epub.file.absolutePath
                if (path in excluded || path in existingPaths) continue
                runCatching {
                    importDiscoveredEpub(epub, preferences = null)
                }
            }
        }

    fun discoverEpubsInDirectory(dir: File): List<DiscoveredEpub> {
        val byPath = linkedMapOf<String, DiscoveredEpub>()
        dir.listFiles().orEmpty()
            .filter {
                it.isFile && !it.name.startsWith(".") &&
                    (it.name.endsWith(".epub", ignoreCase = true) || it.name.endsWith(".txt", ignoreCase = true))
            }
            .forEach { f ->
                byPath[f.absolutePath] = DiscoveredEpub(name = f.name, file = f)
            }

        // Also query MediaStore for .epub / .txt files in this directory
        runCatching {
            val collection = MediaStore.Files.getContentUri("external")
            val projection = arrayOf(
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.DATA
            )
            val selection = "${MediaStore.Files.FileColumns.DATA} LIKE ?"
            val dirPrefix = dir.absolutePath.trimEnd('/') + "/%"
            context.contentResolver.query(
                collection,
                projection,
                selection,
                arrayOf(dirPrefix),
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                while (cursor.moveToNext()) {
                    val dataPath = cursor.getString(dataCol) ?: continue
                    if (!dataPath.endsWith(".epub", ignoreCase = true) && !dataPath.endsWith(".txt", ignoreCase = true)) {
                        continue
                    }
                    val fileObj = File(dataPath)
                    if (fileObj.parentFile?.absolutePath == dir.absolutePath && !byPath.containsKey(dataPath)) {
                        val id = cursor.getLong(idCol)
                        val uri = ContentUris.withAppendedId(collection, id)
                        val displayName = cursor.getString(nameCol) ?: fileObj.name
                        byPath[dataPath] = DiscoveredEpub(name = displayName, file = fileObj, contentUri = uri)
                    }
                }
            }
        }
        return byPath.values.sortedBy { it.name.lowercase() }
    }

    fun resolveUploadTargetFile(fileName: String, folderName: String): Pair<File, String> {
        val safeFolder = sanitizeFolderName(folderName)
        val targetDir = File(epubsRootDir, safeFolder).apply { mkdirs() }
        val cleanName = fileName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[<>:\"/\\\\|?*]"), "_")
            .ifBlank { "book_${System.currentTimeMillis()}.epub" }
        val finalName = if (cleanName.endsWith(".epub", ignoreCase = true) || cleanName.endsWith(".txt", ignoreCase = true)) {
            cleanName
        } else {
            "$cleanName.epub"
        }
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
