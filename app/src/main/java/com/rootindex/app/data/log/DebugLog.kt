package com.rootindex.app.data.log

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What was said over the cable, kept in memory only. It is meant to be copied and shared when something
 * fails, so values that identify a phone or could unlock it are hidden before they are stored.
 */
object DebugLog {

    private const val MAX_LINES = 1500
    private val PRIVATE = Regex("serialno|serial-?number|token|imei|unlock_data", RegexOption.IGNORE_CASE)

    private val state = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = state

    fun add(text: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val added = text.lines().filter { it.isNotBlank() }.map { "$time  ${hide(it)}" }
        if (added.isNotEmpty()) state.update { (it + added).takeLast(MAX_LINES) }
    }

    fun clear() {
        state.value = emptyList()
    }

    /** Replaces a whole line that mentions something private, keeping only which thing it was. */
    fun hide(line: String): String {
        val found = PRIVATE.find(line) ?: return line
        return line.substring(0, found.range.last + 1) + " (hidden)"
    }
}
