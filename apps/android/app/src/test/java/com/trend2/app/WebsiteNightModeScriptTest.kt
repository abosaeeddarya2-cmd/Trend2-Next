package com.trend2.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebsiteNightModeScriptTest {
    @Test fun enabledScriptHasDarkCssAndIdempotentObserver() {
        val script = WebsiteNightModeScript.build(true)
        assertTrue(script.contains("color-scheme:dark"))
        assertTrue(script.contains("style.textContent!==css"))
        assertTrue(script.contains("onlyOwnStyleChanges"))
        assertTrue(script.contains("window.__trend2NightObserver.observe(root"))
        assertFalse(script.contains("style.textContent=JSON.parse"))
    }

    @Test fun disabledScriptRemovesTheInjectedThemeAndDisconnectsObserver() {
        val script = WebsiteNightModeScript.build(false)
        assertTrue(script.contains("style.parentNode.removeChild(style)"))
        assertTrue(script.contains("window.__trend2NightObserver.disconnect()"))
    }
}
