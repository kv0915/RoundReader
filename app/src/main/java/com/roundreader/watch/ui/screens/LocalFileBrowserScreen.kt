package com.roundreader.watch.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.roundreader.watch.R
import com.roundreader.watch.data.BookRepository
import com.roundreader.watch.data.DiscoveredEpub
import com.roundreader.watch.ui.components.RoundScreenGeometry
import com.roundreader.watch.ui.theme.RoundColors
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import java.io.File

private sealed interface BrowserEntry {
    data class Directory(val file: File) : BrowserEntry
    data class Epub(val item: DiscoveredEpub) : BrowserEntry
}

@Composable
fun LocalFileBrowserScreen(
    repository: BookRepository,
    rotaryScrollFlow: SharedFlow<Float>,
    isImporting: Boolean,
    selectFolderMode: Boolean = false,
    onSelectEpub: (DiscoveredEpub) -> Unit,
    onSelectFolder: (File) -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }

    val rootDir = remember { Environment.getExternalStorageDirectory() }
    val initialDir = remember {
        val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        val downloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        when {
            docsDir != null && docsDir.exists() && docsDir.isDirectory -> docsDir
            downloadDir != null && downloadDir.exists() && downloadDir.isDirectory -> downloadDir
            else -> rootDir
        }
    }

    var currentDir by remember { mutableStateOf(initialDir) }
    var hasPermission by remember { mutableStateOf(hasStoragePermission(context)) }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    val legacyPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted || hasStoragePermission(context)
        if (!hasPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            openStoragePermissionSettings(context)
        }
        refreshTrigger++
    }

    // Re-check permission when returning from system Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasPermission = hasStoragePermission(context)
                refreshTrigger++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
        rotaryScrollFlow.collect { delta ->
            scope.launch {
                listState.scrollBy(delta * 52f)
            }
        }
    }

    val entries = remember(currentDir, hasPermission, refreshTrigger, selectFolderMode) {
        if (!hasPermission) {
            emptyList()
        } else {
            val dirs = currentDir.listFiles().orEmpty()
                .filter { it.isDirectory && !it.name.startsWith(".") }
                .sortedBy { it.name.lowercase() }
                .map { BrowserEntry.Directory(it) }
            val epubs = if (selectFolderMode) {
                emptyList()
            } else {
                repository.discoverEpubsInDirectory(currentDir)
                    .map { BrowserEntry.Epub(it) }
            }
            dirs + epubs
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
        val horizontalPad = RoundScreenGeometry.safeHorizontalPadding(maxWidth)
        val verticalPad = RoundScreenGeometry.safeVerticalPadding(maxHeight)

        if (!hasPermission) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = horizontalPad + 6.dp, vertical = verticalPad),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = stringResource(R.string.storage_permission_hint),
                    fontSize = 13.sp,
                    color = RoundColors.ReadingText,
                    textAlign = TextAlign.Center,
                    lineHeight = 19.sp
                )
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    shape = CircleShape,
                    color = RoundColors.SurfaceElevated,
                    border = BorderStroke(1.dp, RoundColors.AccentAmber),
                    modifier = Modifier.clickable {
                        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
                            legacyPermissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                        } else {
                            openStoragePermissionSettings(context)
                        }
                    }
                ) {
                    Text(
                        text = stringResource(R.string.grant_storage_permission),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = RoundColors.AccentAmber,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = CircleShape,
                    color = RoundColors.SurfaceDark,
                    border = BorderStroke(1.dp, RoundColors.BorderSubtle),
                    modifier = Modifier.clickable(onClick = onBack)
                ) {
                    Text(
                        text = stringResource(R.string.back_to_bookshelf),
                        fontSize = 12.sp,
                        color = RoundColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            }
        } else {
            val canGoUp = currentDir.absolutePath != rootDir.absolutePath && currentDir.parentFile != null

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = horizontalPad,
                    end = horizontalPad,
                    top = verticalPad + 6.dp,
                    bottom = verticalPad + 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                item(key = "browser_header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = currentDir.name.ifBlank { "/" },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = RoundColors.AccentAmber,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        if (selectFolderMode) {
                            Surface(
                                shape = CircleShape,
                                color = RoundColors.SurfaceElevated,
                                border = BorderStroke(1.dp, RoundColors.AccentAmber),
                                modifier = Modifier.clickable { onSelectFolder(currentDir) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = RoundColors.AccentAmber,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.set_as_default_folder),
                                        fontSize = 13.sp,
                                        color = RoundColors.AccentAmber
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                        Surface(
                            shape = CircleShape,
                            color = RoundColors.SurfaceElevated,
                            border = BorderStroke(1.dp, RoundColors.BorderSubtle),
                            modifier = Modifier.clickable {
                                if (canGoUp) {
                                    currentDir.parentFile?.let { parent ->
                                        currentDir = parent
                                        scope.launch { listState.scrollToItem(0) }
                                    }
                                } else {
                                    onBack()
                                }
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = null,
                                    tint = RoundColors.AccentCyan,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = if (canGoUp) {
                                        stringResource(R.string.parent_dir)
                                    } else {
                                        stringResource(R.string.back_to_bookshelf)
                                    },
                                    fontSize = 13.sp,
                                    color = RoundColors.TextPrimary
                                )
                            }
                        }
                    }
                }

                if (entries.isEmpty()) {
                    item(key = "empty_dir") {
                        Text(
                            text = stringResource(R.string.empty_folder),
                            fontSize = 13.sp,
                            color = RoundColors.TextSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 20.dp)
                        )
                    }
                } else {
                    items(
                        entries,
                        key = {
                            when (it) {
                                is BrowserEntry.Directory -> "d_${it.file.absolutePath}"
                                is BrowserEntry.Epub -> "e_${it.item.file.absolutePath}"
                            }
                        }
                    ) { entry ->
                        val isDir = entry is BrowserEntry.Directory
                        val displayName = when (entry) {
                            is BrowserEntry.Directory -> entry.file.name
                            is BrowserEntry.Epub -> entry.item.name
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = RoundColors.SurfaceDark,
                            border = BorderStroke(1.dp, RoundColors.BorderSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !isImporting) {
                                    when (entry) {
                                        is BrowserEntry.Directory -> {
                                            currentDir = entry.file
                                            scope.launch { listState.scrollToItem(0) }
                                        }
                                        is BrowserEntry.Epub -> {
                                            onSelectEpub(entry.item)
                                        }
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (isDir) Icons.Rounded.Folder else Icons.Rounded.MenuBook,
                                    contentDescription = null,
                                    tint = if (isDir) RoundColors.AccentAmber else RoundColors.AccentCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = displayName,
                                    fontSize = 14.sp,
                                    color = RoundColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (isImporting) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(RoundColors.PureBlack.copy(alpha = 0.85f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        color = RoundColors.AccentAmber,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.importing_epub),
                        fontSize = 13.sp,
                        color = RoundColors.TextPrimary
                    )
                }
            }
        }
    }
}

private fun openStoragePermissionSettings(context: Context) {
    val pkgUri = Uri.parse("package:${context.packageName}")
    val candidates = listOf(
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkgUri),
        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
    )
    for (intent in candidates) {
        val launched = runCatching {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.isSuccess
        if (launched) return
    }
    Toast.makeText(
        context,
        "当前手表系统不支持直接跳转权限页，请使用 Wi-Fi 传书",
        Toast.LENGTH_LONG
    ).show()
}

private fun hasStoragePermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()) {
        return true
    }
    if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }
    return false
}
