package com.roundreader.watch.epub

data class EpubTocItem(
    val title: String,
    val chapterIndex: Int,
    val href: String
)

data class EpubMetadata(
    val title: String,
    val author: String,
    val coverBytes: ByteArray? = null,
    val spineHrefs: List<String>,
    val tocItems: List<EpubTocItem>
)

data class EpubChapterContent(
    val index: Int,
    val title: String,
    val paragraphs: List<String>
)
