package com.trend2.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedLinkInputParserTest {
    @Test fun blankLinesDoNotShiftLabelIndexes() {
        val rows = SavedLinkInputParser.parse(
            "https://www.trendyol.com/sr?q=one\n\nhttps://www.trendyol.com/sr?q=two\n   ",
            "First link\nblank row label\nSecond link\nunused"
        )
        assertEquals(2, rows.size)
        assertEquals(0, rows[0].lineIndex)
        assertEquals("First link", rows[0].label)
        assertEquals(2, rows[1].lineIndex)
        assertEquals("Second link", rows[1].label)
    }

    @Test fun trimsUrlsAndLabelsButKeepsSourceLineNumber() {
        val rows = SavedLinkInputParser.parse(
            "  https://www.trendyol.com/sr?q=tea  \n\n https://www.trendyol.com/kategori/elektronik ",
            " Tea \n\n Electronics "
        )
        assertEquals(2, rows.size)
        assertEquals("https://www.trendyol.com/sr?q=tea", rows[0].url)
        assertEquals("Tea", rows[0].label)
        assertEquals(2, rows[1].lineIndex)
        assertEquals("Electronics", rows[1].label)
        assertTrue(rows.none { it.url.isBlank() })
    }
}
