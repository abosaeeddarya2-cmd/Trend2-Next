package com.trend2.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebsiteNightModeScriptTest {
    @Test fun enabledThemeUsesTrend2RootClassAndPreservesProductImages() {
        val script = WebsiteNightModeScript.build(true)
        assertTrue(script.contains("trend2-next-browser-dark"))
        assertTrue(script.contains("[class*='prdct']"))
        assertTrue(script.contains("[class*='srch']"))
        assertTrue(script.contains("filter:none!important"))
        assertTrue(script.contains("root.classList.add(className)"))
        assertFalse(script.contains("filter:invert"))
    }

    @Test fun disabledThemeRemovesClassAndInjectedStyle() {
        val script = WebsiteNightModeScript.build(false)
        assertTrue(script.contains("root.classList.remove(className)"))
        assertTrue(script.contains("style.parentNode.removeChild(style)"))
        assertTrue(script.contains("root.style.colorScheme=''"))
    }
}
