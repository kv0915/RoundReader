package com.roundreader.watch.ui.screens

import android.graphics.BitmapFactory
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roundreader.watch.R
import com.roundreader.watch.data.BookEntity
import com.roundreader.watch.ui.components.RoundScreenGeometry
import com.roundreader.watch.ui.theme.RoundColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private object CoverThumbnailCache {
    private val cache = LruCache<String, ImageBitmap>(64)

    fun get(path: String?): ImageBitmap? = path?.let { cache.get(it) }

    suspend fun loadDownsampled(path: String): ImageBitmap? = withContext(Dispatchers.IO) {
        cache.get(path)?.let { return@withContext it }
        val file = File(path)
        if (!file.exists()) return@withContext null
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sampleSize = 1
            val targetPx = 128
            while (bounds.outWidth / (sampleSize * 2) >= targetPx &&
                bounds.outHeight / (sampleSize * 2) >= targetPx
            ) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeFile(path, opts)?.asImageBitmap()?.also { bmp ->
                cache.put(path, bmp)
            }
        }.getOrNull()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BookshelfScreen(
    books: List<BookEntity>?,
    defaultFolderPath: String?,
    rotaryScrollFlow: SharedFlow<Float>,
    onOpenBook: (BookEntity) -> Unit,
    onOpenWifiTransfer: () -> Unit,
    onPickLocalEpub: () -> Unit,
    onPickDefaultFolder: () -> Unit,
    onDeleteBook: (BookEntity) -> Unit
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    var bookToDelete by remember { mutableStateOf<BookEntity?>(null) }
    var showActionMenu by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
        rotaryScrollFlow.collect { delta ->
            scope.launch {
                listState.scrollBy(delta * 48f)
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
                scope.launch {
                    listState.scrollBy(event.verticalScrollPixels)
                }
                true
            }
    ) {
        val screenWidth = maxWidth
        val screenHeight = maxHeight
        val horizontalPad = RoundScreenGeometry.safeHorizontalPadding(screenWidth)
        val verticalPad = RoundScreenGeometry.safeVerticalPadding(screenHeight)

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = horizontalPad,
                end = horizontalPad,
                top = verticalPad,
                bottom = verticalPad + 12.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = RoundColors.TextPrimary,
                        letterSpacing = 0.5.sp
                    )
                    Surface(
                        shape = CircleShape,
                        color = RoundColors.SurfaceElevated,
                        border = BorderStroke(1.dp, RoundColors.BorderSubtle),
                        modifier = Modifier.clickable { showActionMenu = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                tint = RoundColors.AccentAmber,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = stringResource(R.string.manage_books),
                                fontSize = 12.sp,
                                color = RoundColors.TextPrimary
                            )
                        }
                    }
                }
            }

            if (books != null && books.isEmpty()) {
                item(key = "empty") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MenuBook,
                            contentDescription = null,
                            tint = RoundColors.AccentAmber.copy(alpha = 0.65f),
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.empty_bookshelf),
                            fontSize = 13.sp,
                            color = RoundColors.TextSecondary,
                            textAlign = TextAlign.Center,
                            lineHeight = 18.sp
                        )
                    }
                }
            } else if (!books.isNullOrEmpty()) {
                items(books, key = { it.id }) { book ->
                    BookCard(
                        book = book,
                        onClick = { onOpenBook(book) },
                        onLongClick = { bookToDelete = book }
                    )
                }
            }
        }

        // Circular Action Menu Overlay
        AnimatedVisibility(
            visible = showActionMenu,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(RoundColors.PureBlack.copy(alpha = 0.88f))
                    .clickable { showActionMenu = false },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = CircleShape,
                    color = RoundColors.SurfaceDark,
                    border = BorderStroke(1.dp, RoundColors.BorderSubtle),
                    modifier = Modifier
                        .size(minOf(screenWidth, screenHeight) * 0.84f)
                        .clip(CircleShape)
                        .clickable(enabled = false) {}
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)
                    ) {
                        ActionPill(
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = RoundColors.AccentAmber,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = stringResource(R.string.import_epub),
                            onClick = {
                                showActionMenu = false
                                onPickLocalEpub()
                            }
                        )
                        val folderLabel = defaultFolderPath?.let { path ->
                            val name = File(path).name.ifBlank { path }
                            "${stringResource(R.string.default_folder)}: $name"
                        } ?: stringResource(R.string.default_folder)
                        ActionPill(
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.Folder,
                                    contentDescription = null,
                                    tint = RoundColors.AccentAmber,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = folderLabel,
                            onClick = {
                                showActionMenu = false
                                onPickDefaultFolder()
                            }
                        )
                        ActionPill(
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.Wifi,
                                    contentDescription = null,
                                    tint = RoundColors.AccentCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = stringResource(R.string.wifi_transfer),
                            onClick = {
                                showActionMenu = false
                                onOpenWifiTransfer()
                            }
                        )
                    }
                }
            }
        }

        // Delete confirmation overlay
        bookToDelete?.let { target ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(RoundColors.PureBlack.copy(alpha = 0.88f))
                    .clickable { bookToDelete = null },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = RoundColors.SurfaceElevated,
                    border = BorderStroke(1.dp, RoundColors.BorderSubtle),
                    modifier = Modifier
                        .padding(horizontal = 28.dp)
                        .clickable(enabled = false) {}
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(R.string.delete_book_title),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = RoundColors.TextPrimary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = target.title,
                            fontSize = 12.sp,
                            color = RoundColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Surface(
                                shape = CircleShape,
                                color = RoundColors.SurfaceDark,
                                border = BorderStroke(1.dp, RoundColors.BorderSubtle),
                                modifier = Modifier.clickable { bookToDelete = null }
                            ) {
                                Text(
                                    text = stringResource(R.string.cancel),
                                    fontSize = 12.sp,
                                    color = RoundColors.TextSecondary,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = RoundColors.DangerMuted.copy(alpha = 0.25f),
                                border = BorderStroke(1.dp, RoundColors.DangerMuted),
                                modifier = Modifier.clickable {
                                    onDeleteBook(target)
                                    bookToDelete = null
                                }
                            ) {
                                Text(
                                    text = stringResource(R.string.delete),
                                    fontSize = 12.sp,
                                    color = RoundColors.TextPrimary,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionPill(
    icon: @Composable () -> Unit,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = RoundColors.SurfaceElevated,
        border = BorderStroke(1.dp, RoundColors.BorderSubtle),
        modifier = Modifier
            .fillMaxWidth(0.92f)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            icon()
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                fontSize = 13.sp,
                color = RoundColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookCard(
    book: BookEntity,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val coverBitmap by produceState<ImageBitmap?>(
        initialValue = CoverThumbnailCache.get(book.coverPath),
        key1 = book.coverPath
    ) {
        val path = book.coverPath
        if (path != null && value == null) {
            value = CoverThumbnailCache.loadDownsampled(path)
        }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = RoundColors.SurfaceDark,
        border = BorderStroke(1.dp, RoundColors.BorderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 30.dp, height = 40.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(RoundColors.SurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                if (coverBitmap != null) {
                    Image(
                        bitmap = coverBitmap,
                        contentDescription = book.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        text = book.title.take(1).ifEmpty { "书" },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = RoundColors.AccentAmber
                    )
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = book.title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = RoundColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = book.author,
                        fontSize = 11.sp,
                        color = RoundColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Text(
                        text = "${book.progressPercent}%",
                        fontSize = 11.sp,
                        color = RoundColors.AccentCyan
                    )
                }
            }
        }
    }
}
