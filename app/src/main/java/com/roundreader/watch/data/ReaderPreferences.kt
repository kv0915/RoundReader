package com.roundreader.watch.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ReaderSettings(
    val fontSizeSp: Float = 18f,
    val lineHeightMultiplier: Float = 1.55f
)

class ReaderPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("reader_prefs", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<ReaderSettings> = _settings.asStateFlow()

    private fun loadSettings(): ReaderSettings {
        val fontSize = prefs.getFloat(KEY_FONT_SIZE, 18f).coerceIn(14f, 26f)
        val lineHeight = prefs.getFloat(KEY_LINE_HEIGHT, 1.55f).coerceIn(1.2f, 2.0f)
        return ReaderSettings(fontSizeSp = fontSize, lineHeightMultiplier = lineHeight)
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

    companion object {
        private const val KEY_FONT_SIZE = "font_size_sp"
        private const val KEY_LINE_HEIGHT = "line_height_multiplier"
    }
}
