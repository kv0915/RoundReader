package com.roundreader.watch.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ReaderSettings(
    val fontSizeSp: Float = 18f,
    val lineHeightMultiplier: Float = 1.55f,
    val rotaryEnabled: Boolean = true,
    val defaultBookshelfDir: String? = null
)

class ReaderPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("reader_prefs", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<ReaderSettings> = _settings.asStateFlow()

    private fun loadSettings(): ReaderSettings {
        val fontSize = prefs.getFloat(KEY_FONT_SIZE, 18f).coerceIn(14f, 26f)
        val lineHeight = prefs.getFloat(KEY_LINE_HEIGHT, 1.55f).coerceIn(1.2f, 2.0f)
        val rotary = prefs.getBoolean(KEY_ROTARY_ENABLED, true)
        val defaultDir = prefs.getString(KEY_DEFAULT_BOOKSHELF_DIR, null)
        return ReaderSettings(
            fontSizeSp = fontSize,
            lineHeightMultiplier = lineHeight,
            rotaryEnabled = rotary,
            defaultBookshelfDir = defaultDir
        )
    }

    fun updateFontSize(newSize: Float) {
        val clamped = newSize.coerceIn(14f, 26f)
        prefs.edit().putFloat(KEY_FONT_SIZE, clamped).apply()
        _settings.value = _settings.value.copy(fontSizeSp = clamped)
    }

    fun updateLineHeight(newMultiplier: Float) {
        val clamped = newMultiplier.coerceIn(1.2f, 2.0f)
        prefs.edit().putFloat(KEY_LINE_HEIGHT, clamped).apply()
        _settings.value = _settings.value.copy(lineHeightMultiplier = clamped)
    }

    fun updateRotaryEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ROTARY_ENABLED, enabled).apply()
        _settings.value = _settings.value.copy(rotaryEnabled = enabled)
    }

    fun updateDefaultBookshelfDir(path: String?) {
        prefs.edit().putString(KEY_DEFAULT_BOOKSHELF_DIR, path).apply()
        _settings.value = _settings.value.copy(defaultBookshelfDir = path)
    }

    fun getExcludedPaths(): Set<String> {
        return prefs.getStringSet(KEY_EXCLUDED_PATHS, emptySet())?.toSet() ?: emptySet()
    }

    fun addExcludedPath(path: String) {
        val updated = getExcludedPaths().toMutableSet().apply { add(path) }
        prefs.edit().putStringSet(KEY_EXCLUDED_PATHS, updated).apply()
    }

    fun removeExcludedPath(path: String) {
        val current = getExcludedPaths()
        if (path in current) {
            val updated = current.toMutableSet().apply { remove(path) }
            prefs.edit().putStringSet(KEY_EXCLUDED_PATHS, updated).apply()
        }
    }

    companion object {
        private const val KEY_FONT_SIZE = "font_size_sp"
        private const val KEY_LINE_HEIGHT = "line_height_multiplier"
        private const val KEY_ROTARY_ENABLED = "rotary_enabled"
        private const val KEY_DEFAULT_BOOKSHELF_DIR = "default_bookshelf_dir"
        private const val KEY_EXCLUDED_PATHS = "excluded_paths"
    }
}
