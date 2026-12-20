package com.trend2.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebsiteNightModeScriptTest {
    @Test fun enabledScriptUsesTrend2RootClassAndWritesOnlyChangedCss() {
        val script = WebsiteNightModeScript.build(true)
        assertTrue(script.contains("trend2-next-browser-dark"))
        assertTrue(script.contains("html.trend2-next-browser-dark"))
        assertTrue(script.contains("style.textContent!=="))
        assertTrue(script.contains("root.classList.add(className)"))
        assertFalse(script.contains("FORCE_DARK_ON"))
    }

    @Test fun disabledScriptRemovesOnlyItsOwnThemeClassAndStyleNode() {
        val script = WebsiteNightModeScript.build(false)
        assertTrue(script.contains("root.classList.remove(className)"))
        assertTrue(script.contains("style.parentNode.removeChild(style)"))
    }
}
