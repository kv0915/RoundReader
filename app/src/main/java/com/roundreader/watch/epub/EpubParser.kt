package com.roundreader.watch.epub

import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

object EpubParser {

    private data class CachedMetadata(
        val cacheKey: String,
        val metadata: EpubMetadata
    )

    @Volatile
    private var cachedMetadata: CachedMetadata? = null

    /**
     * Fast O(1) metadata & TOC extraction using ZipFile central directory (no full-book decompression).
     */
    fun parseMetadata(file: File): EpubMetadata {
        val key = "${file.absolutePath}:${file.length()}:${file.lastModified()}"
        cachedMetadata?.let { if (it.cacheKey == key) return it.metadata }

        ZipFile(file).use { zip ->
            val entryByNormalizedName = linkedMapOf<String, ZipEntry>()
            val entryByLowerName = hashMapOf<String, ZipEntry>()
            val enumeration = zip.entries()
            while (enumeration.hasMoreElements()) {
                val entry = enumeration.nextElement()
                if (!entry.isDirectory) {
                    val norm = normalizeZipPath(entry.name)
                    entryByNormalizedName[norm] = entry
                    entryByLowerName[norm.lowercase()] = entry
                }
            }

            fun readEntry(path: String): ByteArray? {
                val norm = normalizeZipPath(path)
                val entry = entryByNormalizedName[norm] ?: entryByLowerName[norm.lowercase()] ?: return null
                return zip.getInputStream(entry).use { it.readBytes() }
            }

            val containerBytes = readEntry("META-INF/container.xml")
            val opfPath = if (containerBytes != null) {
                val doc = Jsoup.parse(String(containerBytes, StandardCharsets.UTF_8), "", Parser.xmlParser())
                doc.selectFirst("rootfile")?.attr("full-path")?.takeIf { it.isNotBlank() }?.let(::normalizeZipPath)
            } else {
                null
            } ?: entryByNormalizedName.keys.firstOrNull { it.endsWith(".opf", ignoreCase = true) } ?: "content.opf"

            val opfBytes = readEntry(opfPath)
                ?: return EpubMetadata(
                    title = file.nameWithoutExtension,
                    author = "Unknown",
                    coverBytes = null,
                    spineHrefs = emptyList(),
                    tocItems = emptyList()
                )

            val metadata = parseOpfAndToc(
                opfBytes = opfBytes,
                opfPath = opfPath,
                fallbackTitle = file.nameWithoutExtension,
                allHtmlKeys = entryByNormalizedName.keys.filter {
                    it.endsWith(".html", true) || it.endsWith(".xhtml", true) || it.endsWith(".htm", true)
                },
                readEntry = ::readEntry
            )

            cachedMetadata = CachedMetadata(key, metadata)
            return metadata
        }
    }

    fun parseMetadata(inputStream: InputStream, fallbackTitle: String = "Untitled"): EpubMetadata {
        val entries = readZipEntries(inputStream)
        val opfPath = resolveOpfPath(entries)
        val opfBytes = findEntry(entries, opfPath)
            ?: return EpubMetadata(
                title = fallbackTitle,
                author = "Unknown",
                coverBytes = null,
                spineHrefs = emptyList(),
                tocItems = emptyList()
            )
        return parseOpfAndToc(
            opfBytes = opfBytes,
            opfPath = opfPath,
            fallbackTitle = fallbackTitle,
            allHtmlKeys = entries.keys.filter {
                it.endsWith(".html", true) || it.endsWith(".xhtml", true) || it.endsWith(".htm", true)
            },
            readEntry = { path -> findEntry(entries, path) }
        )
    }

    private fun parseOpfAndToc(
        opfBytes: ByteArray,
        opfPath: String,
        fallbackTitle: String,
        allHtmlKeys: List<String>,
        readEntry: (String) -> ByteArray?
    ): EpubMetadata {
        val opfDir = opfPath.substringBeforeLast('/', missingDelimiterValue = "")
        val opfDoc = Jsoup.parse(String(opfBytes, StandardCharsets.UTF_8), "", Parser.xmlParser())
        val title = opfDoc.selectFirst("metadata > dc|title, dc\\:title, title")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() } ?: fallbackTitle
        val author = opfDoc.selectFirst("metadata > dc|creator, dc\\:creator, creator")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() } ?: "未知作者"

        val manifestHrefById = mutableMapOf<String, String>()
        var navHref: String? = null
        var ncxId: String? = null
        val coverId: String? = opfDoc.selectFirst("metadata > meta[name=cover]")?.attr("content")
        var coverHref: String? = null

        for (item in opfDoc.select("manifest > item")) {
            val id = item.attr("id")
            val href = decodeHref(item.attr("href"))
            val mediaType = item.attr("media-type")
            val properties = item.attr("properties")
            val fullPath = resolveRelativePath(opfDir, href)

            if (id.isNotEmpty()) {
                manifestHrefById[id] = fullPath
            }
            if (properties.contains("nav") && navHref == null) {
                navHref = fullPath
            }
            if (properties.contains("cover-image") && coverHref == null) {
                coverHref = fullPath
            }
            if (mediaType == "application/x-dtbncx+xml" && ncxId == null) {
                ncxId = id
            }
        }

        if (coverHref == null && !coverId.isNullOrBlank()) {
            coverHref = manifestHrefById[coverId]
        }
        val coverBytes = coverHref?.let(readEntry)

        val spineElement = opfDoc.selectFirst("spine")
        if (ncxId == null) {
            ncxId = spineElement?.attr("toc")?.takeIf { it.isNotBlank() }
        }
        val spineHrefs = mutableListOf<String>()
        for (itemref in opfDoc.select("spine > itemref")) {
            val idref = itemref.attr("idref")
            val path = manifestHrefById[idref]
            if (path != null) {
                spineHrefs.add(path)
            }
        }

        if (spineHrefs.isEmpty()) {
            allHtmlKeys.sorted().forEach { spineHrefs.add(it) }
        }

        val tocItems = mutableListOf<EpubTocItem>()
        if (navHref != null) {
            readEntry(navHref)?.let { navBytes ->
                tocItems.addAll(parseNavXhtml(navBytes, navHref, spineHrefs))
            }
        }
        if (tocItems.isEmpty() && ncxId != null) {
            val ncxPath = manifestHrefById[ncxId]
            if (ncxPath != null) {
                readEntry(ncxPath)?.let { ncxBytes ->
                    tocItems.addAll(parseTocNcx(ncxBytes, ncxPath, spineHrefs))
                }
            }
        }
        if (tocItems.isEmpty()) {
            spineHrefs.forEachIndexed { index, href ->
                tocItems.add(
                    EpubTocItem(
                        title = "第 ${index + 1} 章",
                        chapterIndex = index,
                        href = href
                    )
                )
            }
        }

        return EpubMetadata(
            title = title,
            author = author,
            coverBytes = coverBytes,
            spineHrefs = spineHrefs,
            tocItems = tocItems
        )
    }

    /**
     * Loads and parses a single chapter in O(1) using ZipFile random access.
     */
    fun loadChapter(
        file: File,
        chapterIndex: Int,
        spineHrefs: List<String>,
        fallbackTitle: String
    ): EpubChapterContent {
        val targetPath = spineHrefs.getOrNull(chapterIndex)
            ?: return EpubChapterContent(chapterIndex, fallbackTitle, listOf("章节内容为空"))

        val normTarget = normalizeZipPath(targetPath)
        ZipFile(file).use { zip ->
            val direct = zip.getEntry(normTarget) ?: zip.getEntry(targetPath)
            val entry = direct ?: run {
                val enumeration = zip.entries()
                var matched: ZipEntry? = null
                while (enumeration.hasMoreElements()) {
                    val candidate = enumeration.nextElement()
                    if (!candidate.isDirectory &&
                        normalizeZipPath(candidate.name).equals(normTarget, ignoreCase = true)
                    ) {
                        matched = candidate
                        break
                    }
                }
                matched
            }

            if (entry != null) {
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                return parseChapterHtml(chapterIndex, bytes, fallbackTitle)
            }
        }
        return EpubChapterContent(chapterIndex, fallbackTitle, listOf("未能读取章节内容"))
    }

    private fun parseChapterHtml(index: Int, bytes: ByteArray, fallbackTitle: String): EpubChapterContent {
        val doc = Jsoup.parse(String(bytes, StandardCharsets.UTF_8))
        doc.select("script, style, head").remove()

        val headingEl = doc.selectFirst("h1, h2, h3")
        val headingTitle = headingEl?.text()?.replace("\u00A0", " ")?.trim()?.takeIf { it.isNotEmpty() }
        val title = headingTitle ?: fallbackTitle

        val paragraphs = mutableListOf<String>()
        val blocks = doc.body()?.select("h1, h2, h3, h4, h5, h6, p, blockquote, li")
        if (!blocks.isNullOrEmpty()) {
            for (el in blocks) {
                if (el === headingEl) continue
                if (el.tagName() == "li" && el.select("p").isNotEmpty()) continue
                val text = el.text().replace("\u00A0", " ").trim()
                if (text.isNotEmpty()) {
                    paragraphs.add(text)
                }
            }
        }

        if (paragraphs.isNotEmpty() &&
            paragraphs[0].replace(Regex("\\s+"), "") == title.replace(Regex("\\s+"), "")
        ) {
            paragraphs.removeAt(0)
        }

        if (paragraphs.isEmpty()) {
            val rawText = doc.body()?.text()?.trim().orEmpty()
            if (rawText.isNotEmpty()) {
                rawText.split(Regex("\\n+"))
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .forEach { paragraphs.add(it) }
            }
        }

        if (paragraphs.isEmpty()) {
            paragraphs.add("（本页无文本内容）")
        }

        return EpubChapterContent(
            index = index,
            title = title,
            paragraphs = paragraphs
        )
    }

    private fun parseNavXhtml(
        navBytes: ByteArray,
        navPath: String,
        spineHrefs: List<String>
    ): List<EpubTocItem> {
        val navDir = navPath.substringBeforeLast('/', missingDelimiterValue = "")
        val doc = Jsoup.parse(String(navBytes, StandardCharsets.UTF_8))
        val navEl = doc.selectFirst("nav[epub:type=toc], nav[role=doc-toc], nav") ?: return emptyList()

        val result = mutableListOf<EpubTocItem>()
        for (a in navEl.select("a[href]")) {
            val label = a.text().trim()
            val rawHref = decodeHref(a.attr("href")).substringBefore('#')
            if (label.isEmpty() || rawHref.isEmpty()) continue
            val resolved = resolveRelativePath(navDir, rawHref)
            val idx = findSpineIndex(spineHrefs, resolved)
            if (idx >= 0) {
                result.add(EpubTocItem(title = label, chapterIndex = idx, href = resolved))
            }
        }
        return result
    }

    private fun parseTocNcx(
        ncxBytes: ByteArray,
        ncxPath: String,
        spineHrefs: List<String>
    ): List<EpubTocItem> {
        val ncxDir = ncxPath.substringBeforeLast('/', missingDelimiterValue = "")
        val doc = Jsoup.parse(String(ncxBytes, StandardCharsets.UTF_8), "", Parser.xmlParser())
        val result = mutableListOf<EpubTocItem>()

        for (navPoint in doc.select("navPoint")) {
            val label = navPoint.selectFirst("> navLabel > text")?.text()?.trim().orEmpty()
            val src = navPoint.selectFirst("> content")?.attr("src")?.let { decodeHref(it).substringBefore('#') }.orEmpty()
            if (label.isEmpty() || src.isEmpty()) continue
            val resolved = resolveRelativePath(ncxDir, src)
            val idx = findSpineIndex(spineHrefs, resolved)
            if (idx >= 0) {
                result.add(EpubTocItem(title = label, chapterIndex = idx, href = resolved))
            }
        }
        return result
    }

    private fun findSpineIndex(spineHrefs: List<String>, target: String): Int {
        val exact = spineHrefs.indexOfFirst { it.equals(target, ignoreCase = true) }
        if (exact >= 0) return exact
        val fileName = target.substringAfterLast('/')
        return spineHrefs.indexOfFirst { it.substringAfterLast('/').equals(fileName, ignoreCase = true) }
    }

    private fun resolveOpfPath(entries: Map<String, ByteArray>): String {
        val containerBytes = findEntry(entries, "META-INF/container.xml")
        if (containerBytes != null) {
            val doc = Jsoup.parse(String(containerBytes, StandardCharsets.UTF_8), "", Parser.xmlParser())
            val fullPath = doc.selectFirst("rootfile")?.attr("full-path")
            if (!fullPath.isNullOrBlank()) {
                return normalizeZipPath(fullPath)
            }
        }
        return entries.keys.firstOrNull { it.endsWith(".opf", ignoreCase = true) } ?: "content.opf"
    }

    private fun readZipEntries(inputStream: InputStream): Map<String, ByteArray> {
        val map = linkedMapOf<String, ByteArray>()
        ZipInputStream(inputStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val name = normalizeZipPath(entry.name)
                    val lower = name.lowercase()
                    val isLikelyUseful = lower.endsWith(".xml") ||
                        lower.endsWith(".opf") ||
                        lower.endsWith(".ncx") ||
                        lower.endsWith(".xhtml") ||
                        lower.endsWith(".html") ||
                        lower.endsWith(".htm") ||
                        lower.contains("cover")
                    if (isLikelyUseful) {
                        map[name] = readStreamBytes(zis)
                    }
                }
                entry = zis.nextEntry
            }
        }
        return map
    }

    private fun readStreamBytes(zis: InputStream): ByteArray {
        val buffer = ByteArray(8192)
        val out = ByteArrayOutputStream()
        var read: Int
        while (zis.read(buffer).also { read = it } != -1) {
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun findEntry(entries: Map<String, ByteArray>, path: String): ByteArray? {
        val normalized = normalizeZipPath(path)
        entries[normalized]?.let { return it }
        return entries.entries.firstOrNull { it.key.equals(normalized, ignoreCase = true) }?.value
    }

    private fun normalizeZipPath(path: String): String {
        return path.replace('\\', '/').trimStart('/')
    }

    private fun resolveRelativePath(baseDir: String, relative: String): String {
        val combined = if (baseDir.isEmpty()) relative else "$baseDir/$relative"
        val parts = combined.split('/')
        val stack = ArrayDeque<String>()
        for (part in parts) {
            when (part) {
                "", "." -> {}
                ".." -> if (stack.isNotEmpty()) stack.removeLast()
                else -> stack.addLast(part)
            }
        }
        return stack.joinToString("/")
    }

    private fun decodeHref(href: String): String {
        return try {
            URLDecoder.decode(href, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            href
        }
    }
}
