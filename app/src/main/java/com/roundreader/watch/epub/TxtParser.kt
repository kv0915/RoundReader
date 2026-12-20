package com.roundreader.watch.epub

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

object TxtParser {

    private val chapterRegex = Regex(
        """^(第[零一二三四五六七八九十百千万两0-9]{1,8}[章回节卷集部篇].{0,35}|Chapter\s+\d+.*)$""",
        RegexOption.IGNORE_CASE
    )

    fun parseMetadata(file: File): EpubMetadata {
        val text = readTextSmart(file)
        val lines = text.lines()
        val chapters = splitChapters(lines)
        val spineHrefs = chapters.indices.map { "txt_chapter_$it" }
        val tocItems = chapters.mapIndexed { idx, (title, _) ->
            EpubTocItem(title = title, chapterIndex = idx, href = "txt_chapter_$idx")
        }
        return EpubMetadata(
            title = file.nameWithoutExtension,
            author = "TXT 本地电子书",
            coverBytes = null,
            spineHrefs = spineHrefs,
            tocItems = tocItems
        )
    }

    fun loadChapter(file: File, chapterIndex: Int, fallbackTitle: String): EpubChapterContent {
        val text = readTextSmart(file)
        val chapters = splitChapters(text.lines())
        val (title, paragraphs) = chapters.getOrNull(chapterIndex)
            ?: (fallbackTitle to listOf("章节内容为空"))
        return EpubChapterContent(
            index = chapterIndex,
            title = title,
            paragraphs = paragraphs.ifEmpty { listOf("（本章无文本内容）") }
        )
    }

    private fun splitChapters(lines: List<String>): List<Pair<String, List<String>>> {
        val result = mutableListOf<Pair<String, List<String>>>()
        var currentTitle = "正文"
        var currentParagraphs = mutableListOf<String>()

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.length <= 45 && chapterRegex.matches(line)) {
                if (currentParagraphs.isNotEmpty()) {
                    result.add(currentTitle to currentParagraphs)
                    currentParagraphs = mutableListOf()
                }
                currentTitle = line
            } else {
                currentParagraphs.add(line)
                if (currentParagraphs.size >= 180) {
                    // Prevent single huge chapter without headings from lagging UI
                    val partIdx = result.size + 1
                    result.add(if (currentTitle == "正文") "第 $partIdx 节" else currentTitle to currentParagraphs)
                    currentParagraphs = mutableListOf()
                    if (currentTitle == "正文") currentTitle = "正文"
                }
            }
        }
        if (currentParagraphs.isNotEmpty() || result.isEmpty()) {
            result.add(currentTitle to currentParagraphs)
        }
        return result
    }

    private fun readTextSmart(file: File): String {
        val bytes = file.readBytes()
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
        }
        return try {
            val decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
            val gbk = runCatching { Charset.forName("GB18030") }.getOrElse { StandardCharsets.UTF_8 }
            String(bytes, gbk)
        }
    }
}
