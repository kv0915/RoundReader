package com.roundreader.watch.epub

import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

object TxtParser {

    private val chapterRegex = Regex(
        """^(第[零一二三四五六七八九十百千万两0-9]{1,8}[章回节卷集部篇].{0,35}|Chapter\s+\d+.*)$""",
        RegexOption.IGNORE_CASE
    )

    private data class CachedTxtBook(
        val cacheKey: String,
        val metadata: EpubMetadata,
        val chapters: List<Pair<String, List<String>>>
    )

    @Volatile
    private var cachedBook: CachedTxtBook? = null

    fun parseMetadata(file: File): EpubMetadata {
        return getOrParseBook(file).metadata
    }

    fun loadChapter(file: File, chapterIndex: Int, fallbackTitle: String): EpubChapterContent {
        val book = getOrParseBook(file)
        val (title, paragraphs) = book.chapters.getOrNull(chapterIndex)
            ?: (fallbackTitle to listOf("章节内容为空"))
        return EpubChapterContent(
            index = chapterIndex,
            title = title,
            paragraphs = paragraphs.ifEmpty { listOf("（本章无文本内容）") }
        )
    }

    @Synchronized
    private fun getOrParseBook(file: File): CachedTxtBook {
        val key = "${file.absolutePath}:${file.length()}:${file.lastModified()}"
        cachedBook?.let { if (it.cacheKey == key) return it }

        val (charset, skipBomBytes) = detectCharset(file)
        val chapters = mutableListOf<Pair<String, List<String>>>()
        var currentTitle = "正文"
        var currentParagraphs = mutableListOf<String>()

        BufferedInputStream(FileInputStream(file), 32 * 1024).use { bis ->
            if (skipBomBytes > 0) {
                bis.skip(skipBomBytes.toLong())
            }
            BufferedReader(InputStreamReader(bis, charset), 32 * 1024).use { reader ->
                var rawLine = reader.readLine()
                while (rawLine != null) {
                    val line = rawLine.trim()
                    if (line.isNotEmpty()) {
                        if (line.length <= 45 && chapterRegex.matches(line)) {
                            if (currentParagraphs.isNotEmpty()) {
                                chapters.add(currentTitle to currentParagraphs)
                                currentParagraphs = mutableListOf()
                            }
                            currentTitle = line
                        } else {
                            currentParagraphs.add(line)
                            if (currentParagraphs.size >= 180) {
                                val partIdx = chapters.size + 1
                                val partTitle = if (currentTitle == "正文") "第 $partIdx 节" else currentTitle
                                chapters.add(Pair(partTitle, currentParagraphs))
                                currentParagraphs = mutableListOf()
                            }
                        }
                    }
                    rawLine = reader.readLine()
                }
            }
        }

        if (currentParagraphs.isNotEmpty() || chapters.isEmpty()) {
            chapters.add(currentTitle to currentParagraphs)
        }

        val spineHrefs = chapters.indices.map { "txt_chapter_$it" }
        val tocItems = chapters.mapIndexed { idx, (title, _) ->
            EpubTocItem(title = title, chapterIndex = idx, href = "txt_chapter_$idx")
        }
        val metadata = EpubMetadata(
            title = file.nameWithoutExtension,
            author = "TXT 本地电子书",
            coverBytes = null,
            spineHrefs = spineHrefs,
            tocItems = tocItems
        )

        return CachedTxtBook(
            cacheKey = key,
            metadata = metadata,
            chapters = chapters
        ).also { cachedBook = it }
    }

    private fun detectCharset(file: File): Pair<Charset, Int> {
        val sample = ByteArray(8192)
        val readCount = FileInputStream(file).use { fis ->
            fis.read(sample).coerceAtLeast(0)
        }
        if (readCount >= 3 &&
            sample[0] == 0xEF.toByte() &&
            sample[1] == 0xBB.toByte() &&
            sample[2] == 0xBF.toByte()
        ) {
            return StandardCharsets.UTF_8 to 3
        }
        // Trim trailing partial multi-byte sequence at sample boundary before UTF-8 validation
        val safeLen = (readCount - 4).coerceAtLeast(0)
        val checkLen = if (readCount < sample.size) readCount else safeLen
        return try {
            val decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(sample, 0, checkLen))
            StandardCharsets.UTF_8 to 0
        } catch (_: Exception) {
            val gbk = runCatching { Charset.forName("GB18030") }.getOrElse { StandardCharsets.UTF_8 }
            gbk to 0
        }
    }
}
