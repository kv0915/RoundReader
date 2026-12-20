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
        val sample = ByteArray(64 * 1024)
        var totalRead = 0
        FileInputStream(file).use { fis ->
            // Read up to 64KB, or continue until we find non-ASCII bytes so ASCII prefaces don't fool UTF-8 detection
            while (totalRead < sample.size) {
                val n = fis.read(sample, totalRead, sample.size - totalRead)
                if (n <= 0) break
                totalRead += n
            }
            if (totalRead >= 3 &&
                sample[0] == 0xEF.toByte() &&
                sample[1] == 0xBB.toByte() &&
                sample[2] == 0xBF.toByte()
            ) {
                return StandardCharsets.UTF_8 to 3
            }
            if (totalRead >= 2 &&
                sample[0] == 0xFF.toByte() &&
                sample[1] == 0xFE.toByte()
            ) {
                return StandardCharsets.UTF_16LE to 2
            }
            if (totalRead >= 2 &&
                sample[0] == 0xFE.toByte() &&
                sample[1] == 0xFF.toByte()
            ) {
                return StandardCharsets.UTF_16BE to 2
            }

            // If first 64KB is pure ASCII, keep scanning in chunks until we hit non-ASCII bytes
            var hasNonAscii = hasNonAsciiBytes(sample, totalRead)
            if (!hasNonAscii) {
                val chunk = ByteArray(64 * 1024)
                var scanned = 0
                while (scanned < 512 * 1024) {
                    val n = fis.read(chunk)
                    if (n <= 0) break
                    scanned += n
                    if (hasNonAsciiBytes(chunk, n)) {
                        System.arraycopy(chunk, 0, sample, 0, n)
                        totalRead = n
                        hasNonAscii = true
                        break
                    }
                }
            }
        }

        // Trim trailing incomplete UTF-8 sequence at buffer boundary
        var checkLen = totalRead
        if (checkLen == sample.size && checkLen > 4) {
            var tail = checkLen - 1
            while (tail >= checkLen - 4 && (sample[tail].toInt() and 0xC0) == 0x80) {
                tail--
            }
            if (tail >= checkLen - 4 && (sample[tail].toInt() and 0x80) != 0) {
                checkLen = tail
            }
        }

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

    private fun hasNonAsciiBytes(buf: ByteArray, len: Int): Boolean {
        for (i in 0 until len) {
            if ((buf[i].toInt() and 0x80) != 0) return true
        }
        return false
    }
}
