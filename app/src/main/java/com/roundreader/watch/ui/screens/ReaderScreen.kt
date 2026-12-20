package com.roundreader.watch.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.roundreader.watch.R
import com.roundreader.watch.data.BookEntity
import com.roundreader.watch.data.BookRepository
import com.roundreader.watch.data.ReaderPreferences
import com.roundreader.watch.epub.EpubChapterContent
import com.roundreader.watch.epub.EpubMetadata
import com.roundreader.watch.ui.components.RoundScreenGeometry
import com.roundreader.watch.ui.theme.RoundColors
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch

@OptIn(FlowPreview::class)
@Composable
fun ReaderScreen(
    book: BookEntity,
    repository: BookRepository,
    preferences: ReaderPreferences,
    rotaryScrollFlow: SharedFlow<Float>,
    onBackToBookshelf: () -> Unit
) {
    val settings by preferences.settings.collectAsState()
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val focusRequester = remember { FocusRequester() }

    var metadata by remember { mutableStateOf<EpubMetadata?>(null) }
    var currentChapterIndex by remember(book.id) { mutableIntStateOf(book.currentChapterIndex) }
    var chapterContent by remember { mutableStateOf<EpubChapterContent?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var showMenu by remember { mutableStateOf(false) }
    var showToc by remember { mutableStateOf(false) }
    var initialJumpDone by remember(book.id) { mutableStateOf(false) }

    val listState = rememberLazyListState()

    fun saveCurrentProgress() {
        val idx = listState.firstVisibleItemIndex
        val offset = listState.firstVisibleItemScrollOffset
        scope.launch {
            repository.saveProgress(
                bookId = book.id,
                chapterIndex = currentChapterIndex,
                itemIndex = idx,
                itemOffset = offset
            )
        }
    }

    // Load book metadata once
    LaunchedEffect(book.id) {
        isLoading = true
        val meta = repository.loadBookMetadata(book.filePath)
        metadata = meta
        val safeChapter = book.currentChapterIndex.coerceIn(0, (meta.spineHrefs.size - 1).coerceAtLeast(0))
        currentChapterIndex = safeChapter
        val tocTitle = meta.tocItems.firstOrNull { it.chapterIndex == safeChapter }?.title
            ?: "第 ${safeChapter + 1} 章"
        chapterContent = repository.loadChapter(book.filePath, safeChapter, meta.spineHrefs, tocTitle)
        isLoading = false
    }

    // Restore exact scroll offset once chapter content is ready
    LaunchedEffect(chapterContent, isLoading) {
        if (!isLoading && chapterContent != null && !initialJumpDone) {
            initialJumpDone = true
            val maxIdx = (chapterContent!!.paragraphs.size).coerceAtLeast(0)
            val targetIdx = book.scrollItemIndex.coerceIn(0, maxIdx)
            listState.scrollToItem(targetIdx, book.scrollItemOffset.coerceAtLeast(0))
        }
    }

    // Switch chapter helper
    fun goToChapter(targetIndex: Int, scrollToEnd: Boolean = false) {
        val meta = metadata ?: return
        val clamped = targetIndex.coerceIn(0, (meta.spineHrefs.size - 1).coerceAtLeast(0))
        if (clamped == currentChapterIndex && chapterContent != null) return
        scope.launch {
            isLoading = true
            currentChapterIndex = clamped
            val tocTitle = meta.tocItems.firstOrNull { it.chapterIndex == clamped }?.title
                ?: "第 ${clamped + 1} 章"
            val loaded = repository.loadChapter(book.filePath, clamped, meta.spineHrefs, tocTitle)
            chapterContent = loaded
            isLoading = false
            val targetItem = if (scrollToEnd) loaded.paragraphs.size else 0
            listState.scrollToItem(targetItem.coerceAtLeast(0), 0)
            repository.saveProgress(book.id, clamped, targetItem.coerceAtLeast(0), 0)
        }
    }

    // Debounced auto-save on scroll
    LaunchedEffect(listState, currentChapterIndex) {
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }
            .debounce(600L)
            .collect { (idx, offset) ->
                if (initialJumpDone) {
                    repository.saveProgress(book.id, currentChapterIndex, idx, offset)
                }
            }
    }

    // Save on pause / screen off / exit
    DisposableEffect(lifecycleOwner, book.id) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                saveCurrentProgress()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            saveCurrentProgress()
        }
    }

    // Rotary crown support (both Compose RotaryScrollEvent and Activity GenericMotionEvent fallback)
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
        rotaryScrollFlow.collect { delta ->
            if (!showMenu && !showToc) {
                scope.launch {
                    listState.scrollBy(delta * 56f)
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(RoundColors.PureBlack)
            .focusRequester(focusRequester)
            .focusable()
            .onRotaryScrollEvent { event ->
                if (!showMenu && !showToc) {
                    scope.launch {
                        listState.scrollBy(event.verticalScrollPixels)
                    }
                    true
                } else {
                    false
                }
            }
    ) {
        val screenWidth = maxWidth
        val screenHeight = maxHeight
        val viewportWidthPx = with(density) { screenWidth.toPx() }
        val viewportHeightPx = with(density) { screenHeight.toPx() }
        val horizontalPadDp = RoundScreenGeometry.safeHorizontalPadding(screenWidth)
        val minHorizPadPx = with(density) { horizontalPadDp.toPx() }
        val verticalPadDp = RoundScreenGeometry.safeVerticalPadding(screenHeight)

        if (isLoading || chapterContent == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    color = RoundColors.AccentAmber,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(28.dp)
                )
            }
        } else {
            val chapter = chapterContent!!
            val totalChapters = metadata?.spineHrefs?.size ?: book.totalChapters

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(chapter.index, totalChapters, showMenu, showToc) {
                        detectTapGestures(
                            onLongPress = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                showMenu = true
                            },
                            onTap = { offset ->
                                if (showMenu || showToc) return@detectTapGestures
                                val isNextZone = offset.y >= size.height * 0.45f ||
                                    (offset.x >= size.width * 0.60f && offset.y >= size.height * 0.25f)

                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch {
                                    val pageDistance = size.height * 0.80f
                                    if (isNextZone) {
                                        if (!listState.canScrollForward && chapter.index < totalChapters - 1) {
                                            goToChapter(chapter.index + 1, scrollToEnd = false)
                                        } else {
                                            listState.animateScrollBy(pageDistance)
                                        }
                                    } else {
                                        if (!listState.canScrollBackward && chapter.index > 0) {
                                            goToChapter(chapter.index - 1, scrollToEnd = true)
                                        } else {
                                            listState.animateScrollBy(-pageDistance)
                                        }
                                    }
                                }
                            }
                        )
                    },
                contentPadding = PaddingValues(
                    top = verticalPadDp,
                    bottom = verticalPadDp + 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy((settings.fontSizeSp * 0.55f).dp)
            ) {
                item(key = "chapter_title_${chapter.index}") {
                    val itemInsetDp by remember(viewportHeightPx, viewportWidthPx) {
                        derivedStateOf {
                            val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 0 }
                            val centerY = if (info != null) {
                                info.offset + info.size / 2f
                            } else {
                                viewportHeightPx / 2f
                            }
                            val insetPx = RoundScreenGeometry.dynamicHorizontalInsetPx(
                                itemCenterY = centerY,
                                viewportHeight = viewportHeightPx,
                                viewportWidth = viewportWidthPx,
                                minPaddingPx = minHorizPadPx
                            )
                            with(density) { insetPx.toDp() }
                        }
                    }

                    Text(
                        text = chapter.title,
                        fontSize = (settings.fontSizeSp + 1f).sp,
                        fontWeight = FontWeight.SemiBold,
                        color = RoundColors.AccentAmber,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = itemInsetDp, vertical = 6.dp)
                    )
                }

                itemsIndexed(
                    items = chapter.paragraphs,
                    key = { idx, _ -> "p_${chapter.index}_$idx" }
                ) { index, paragraph ->
                    val listIndex = index + 1
                    val dynamicPadDp by remember(viewportHeightPx, viewportWidthPx, listIndex) {
                        derivedStateOf {
                            val info = listState.layoutInfo.visibleItemsInfo
                                .firstOrNull { it.index == listIndex }
                            val centerY = if (info != null) {
                                (info.offset + info.size / 2f).coerceIn(0f, viewportHeightPx)
                            } else {
                                viewportHeightPx / 2f
                            }
                            val insetPx = RoundScreenGeometry.dynamicHorizontalInsetPx(
                                itemCenterY = centerY,
                                viewportHeight = viewportHeightPx,
                                viewportWidth = viewportWidthPx,
                                minPaddingPx = minHorizPadPx
                            )
                            with(density) { insetPx.toDp() }
                        }
                    }

                    Text(
                        text = paragraph,
                        fontSize = settings.fontSizeSp.sp,
                        lineHeight = (settings.fontSizeSp * settings.lineHeightMultiplier).sp,
                        color = RoundColors.ReadingText,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = dynamicPadDp)
                    )
                }

                item(key = "chapter_footer_${chapter.index}") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (chapter.index < totalChapters - 1) {
                            Surface(
                                shape = CircleShape,
                                color = RoundColors.SurfaceDark,
                                border = BorderStroke(1.dp, RoundColors.BorderSubtle),
                                modifier = Modifier.clickable {
                                    goToChapter(chapter.index + 1)
                                }
                            ) {
                                Text(
                                    text = stringResource(R.string.next_chapter),
                                    fontSize = 12.sp,
                                    color = RoundColors.AccentCyan,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }
                        } else {
                            Text(
                                text = stringResource(R.string.end_of_book),
                                fontSize = 11.sp,
                                color = RoundColors.TextSecondary
                            )
                        }
                    }
                }
            }
        }

        // Long-press Circular Control Menu
        AnimatedVisibility(
            visible = showMenu && !showToc,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(RoundColors.PureBlack.copy(alpha = 0.85f))
                    .clickable { showMenu = false },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = CircleShape,
                    color = RoundColors.SurfaceDark,
                    border = BorderStroke(1.dp, RoundColors.BorderSubtle),
                    modifier = Modifier
                        .size((minOf(screenWidth, screenHeight) * 0.82f))
                        .clip(CircleShape)
                        .clickable(enabled = false) {}
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceEvenly
                    ) {
                        // Chapter info
                        Text(
                            text = "${currentChapterIndex + 1} / ${(metadata?.spineHrefs?.size ?: book.totalChapters).coerceAtLeast(1)}",
                            fontSize = 11.sp,
                            color = RoundColors.AccentAmber
                        )

                        // Font size stepper
                        StepperRow(
                            label = stringResource(R.string.font_size),
                            valueText = "${settings.fontSizeSp.toInt()}sp",
                            onMinus = { preferences.updateFontSize(settings.fontSizeSp - 1f) },
                            onPlus = { preferences.updateFontSize(settings.fontSizeSp + 1f) }
                        )

                        // Line height stepper
                        StepperRow(
                            label = stringResource(R.string.line_spacing),
                            valueText = String.format("%.1fx", settings.lineHeightMultiplier),
                            onMinus = { preferences.updateLineHeight(settings.lineHeightMultiplier - 0.1f) },
                            onPlus = { preferences.updateLineHeight(settings.lineHeightMultiplier + 0.1f) }
                        )

                        // TOC & Back to Bookshelf
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MenuPill(
                                icon = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.List,
                                        contentDescription = null,
                                        tint = RoundColors.AccentCyan,
                                        modifier = Modifier.size(14.dp)
                                    )
                                },
                                label = stringResource(R.string.toc),
                                onClick = {
                                    showToc = true
                                }
                            )
                            MenuPill(
                                icon = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = null,
                                        tint = RoundColors.AccentAmber,
                                        modifier = Modifier.size(14.dp)
                                    )
                                },
                                label = stringResource(R.string.bookshelf),
                                onClick = {
                                    saveCurrentProgress()
                                    showMenu = false
                                    onBackToBookshelf()
                                }
                            )
                        }
                    }
                }
            }
        }

        // TOC Overlay
        AnimatedVisibility(
            visible = showToc,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            val tocItems = metadata?.tocItems.orEmpty()
            val tocListState = rememberLazyListState()

            LaunchedEffect(showToc) {
                val activePos = tocItems.indexOfFirst { it.chapterIndex == currentChapterIndex }
                if (activePos > 0) {
                    tocListState.scrollToItem(activePos)
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(RoundColors.PureBlack.copy(alpha = 0.95f))
            ) {
                LazyColumn(
                    state = tocListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = horizontalPadDp,
                        end = horizontalPadDp,
                        top = verticalPadDp,
                        bottom = verticalPadDp + 12.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item(key = "toc_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.toc),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = RoundColors.AccentAmber
                            )
                            Text(
                                text = stringResource(R.string.close),
                                fontSize = 12.sp,
                                color = RoundColors.AccentCyan,
                                modifier = Modifier.clickable {
                                    showToc = false
                                    showMenu = false
                                }
                            )
                        }
                    }

                    itemsIndexed(tocItems, key = { idx, item -> "toc_${idx}_${item.chapterIndex}" }) { _, item ->
                        val isCurrent = item.chapterIndex == currentChapterIndex
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isCurrent) RoundColors.SurfaceElevated else RoundColors.SurfaceDark,
                            border = BorderStroke(
                                1.dp,
                                if (isCurrent) RoundColors.AccentAmber.copy(alpha = 0.6f) else RoundColors.BorderSubtle
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showToc = false
                                    showMenu = false
                                    goToChapter(item.chapterIndex)
                                }
                        ) {
                            Text(
                                text = item.title,
                                fontSize = 12.sp,
                                color = if (isCurrent) RoundColors.AccentAmber else RoundColors.ReadingText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepperRow(
    label: String,
    valueText: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = RoundColors.TextSecondary,
            modifier = Modifier.width(34.dp)
        )
        Surface(
            shape = CircleShape,
            color = RoundColors.SurfaceElevated,
            border = BorderStroke(1.dp, RoundColors.BorderSubtle),
            modifier = Modifier
                .size(28.dp)
                .clickable(onClick = onMinus)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription = null,
                    tint = RoundColors.TextPrimary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        Text(
            text = valueText,
            fontSize = 12.sp,
            color = RoundColors.TextPrimary,
            modifier = Modifier.width(36.dp),
            textAlign = TextAlign.Center
        )
        Surface(
            shape = CircleShape,
            color = RoundColors.SurfaceElevated,
            border = BorderStroke(1.dp, RoundColors.BorderSubtle),
            modifier = Modifier
                .size(28.dp)
                .clickable(onClick = onPlus)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = RoundColors.TextPrimary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun MenuPill(
    icon: @Composable () -> Unit,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = RoundColors.SurfaceElevated,
        border = BorderStroke(1.dp, RoundColors.BorderSubtle),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            icon()
            Text(
                text = label,
                fontSize = 11.sp,
                color = RoundColors.TextPrimary
            )
        }
    }
}
