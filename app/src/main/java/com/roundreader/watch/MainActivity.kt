package com.roundreader.watch

import android.os.Bundle
import android.view.InputDevice
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.roundreader.watch.data.AppDatabase
import com.roundreader.watch.data.BookEntity
import com.roundreader.watch.data.BookRepository
import com.roundreader.watch.data.ReaderPreferences
import com.roundreader.watch.ui.components.EdgeSwipeBackContainer
import com.roundreader.watch.ui.screens.BookshelfScreen
import com.roundreader.watch.ui.screens.LocalFileBrowserScreen
import com.roundreader.watch.ui.screens.ReaderScreen
import com.roundreader.watch.ui.screens.WifiTransferScreen
import com.roundreader.watch.ui.theme.RoundReaderTheme
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

sealed interface AppRoute {
    data object Bookshelf : AppRoute
    data class Reader(val book: BookEntity) : AppRoute
    data object WifiTransfer : AppRoute
    data object FileBrowser : AppRoute
}

class MainActivity : ComponentActivity() {

    private val rotaryScrollFlow = MutableSharedFlow<Float>(extraBufferCapacity = 32)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Fullscreen immersive OLED layout
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()

        val db = AppDatabase.getInstance(applicationContext)
        val repository = BookRepository(applicationContext, db.bookDao())
        val preferences = ReaderPreferences(applicationContext)

        setContent {
            RoundReaderTheme {
                val books by repository.observeAllBooks().collectAsState(initial = emptyList())
                var currentRoute by remember { mutableStateOf<AppRoute>(AppRoute.Bookshelf) }
                var isImportingFile by remember { mutableStateOf(false) }
                val scope = rememberCoroutineScope()

                // Keep system bars hidden when switching routes
                LaunchedEffect(currentRoute) {
                    hideSystemBars()
                }

                val canGoBack = currentRoute != AppRoute.Bookshelf
                val navigateBack = {
                    currentRoute = AppRoute.Bookshelf
                }

                BackHandler(enabled = canGoBack) {
                    navigateBack()
                }

                EdgeSwipeBackContainer(
                    enabled = canGoBack,
                    onBack = navigateBack
                ) {
                    when (val route = currentRoute) {
                        AppRoute.Bookshelf -> {
                            BookshelfScreen(
                                books = books,
                                rotaryScrollFlow = rotaryScrollFlow,
                                onOpenBook = { book ->
                                    scope.launch {
                                        val latest = repository.getBookById(book.id) ?: book
                                        currentRoute = AppRoute.Reader(latest)
                                    }
                                },
                                onOpenWifiTransfer = {
                                    currentRoute = AppRoute.WifiTransfer
                                },
                                onPickLocalEpub = {
                                    currentRoute = AppRoute.FileBrowser
                                },
                                onDeleteBook = { book ->
                                    scope.launch {
                                        repository.deleteBook(book)
                                    }
                                }
                            )
                        }

                        AppRoute.FileBrowser -> {
                            LocalFileBrowserScreen(
                                rotaryScrollFlow = rotaryScrollFlow,
                                isImporting = isImportingFile,
                                onSelectEpub = { file ->
                                    if (!isImportingFile) {
                                        isImportingFile = true
                                        scope.launch {
                                            repository.importPickedFile(file).fold(
                                                onSuccess = { book ->
                                                    Toast.makeText(
                                                        this@MainActivity,
                                                        getString(R.string.import_success, book.title),
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                    currentRoute = AppRoute.Bookshelf
                                                },
                                                onFailure = { err ->
                                                    Toast.makeText(
                                                        this@MainActivity,
                                                        getString(R.string.import_failed, err.message ?: ""),
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            )
                                            isImportingFile = false
                                        }
                                    }
                                },
                                onBack = navigateBack
                            )
                        }

                        is AppRoute.Reader -> {
                            ReaderScreen(
                                book = route.book,
                                repository = repository,
                                preferences = preferences,
                                rotaryScrollFlow = rotaryScrollFlow,
                                onBackToBookshelf = navigateBack
                            )
                        }

                        AppRoute.WifiTransfer -> {
                            WifiTransferScreen(
                                repository = repository,
                                bookDao = db.bookDao(),
                                onBack = navigateBack
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
        }
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_SCROLL &&
            ev.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)
        ) {
            val delta = -ev.getAxisValue(MotionEvent.AXIS_SCROLL)
            if (delta != 0f) {
                rotaryScrollFlow.tryEmit(delta)
                return true
            }
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}
