package com.trend2.app

internal data class ParsedSavedLinkInput(
    val lineIndex: Int,
    val url: String,
    val label: String
)

/** Keeps original line numbers so blank lines never shift labels or validation errors. */
internal object SavedLinkInputParser {
    fun parse(urlText: String, labelText: String): List<ParsedSavedLinkInput> {
        val labels = labelText.lines()
        return urlText.lines().mapIndexedNotNull { index, raw ->
            val url = raw.trim()
            if (url.isBlank()) null
            else ParsedSavedLinkInput(index, url, labels.getOrNull(index)?.trim().orEmpty())
        }
    }
}
