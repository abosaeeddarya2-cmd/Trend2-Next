package com.trend2.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebsiteNightModeScriptTest {
    @Test fun enabledScriptUsesTheTrend2RootClassAndKeepsStyleWritesIdempotent() {
        val script = WebsiteNightModeScript.build(true)
        assertTrue(script.contains("trend2-next-browser-dark"))
        assertTrue(script.contains("html.${className}"))
        assertTrue(script.contains("style.textContent!==$cssLiteral"))
        assertTrue(script.contains("root.classList.add(className)"))
        assertFalse(script.contains("FORCE_DARK_ON"))
    }

    @Test fun disabledScriptRemovesOnlyItsOwnThemeClassAndStyleNode() {
        val script = WebsiteNightModeScript.build(false)
        assertTrue(script.contains("root.classList.remove(className)"))
        assertTrue(script.contains("style.parentNode.removeChild(style)"))
    }
}
