package app.toque.core

import app.toque.core.system.NavBarSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavBarSettingTest {
    private val bar = NavBarSetting.SERVICE
    private val other = "com.exemple/com.exemple.Aide"

    @Test fun otherServicesAreKept() {
        assertEquals("settings put secure enabled_accessibility_services '$other' && settings put secure accessibility_enabled 1",
            NavBarSetting.command("$other:$bar", show = false))
        assertEquals("settings put secure enabled_accessibility_services '$other:$bar' && settings put secure accessibility_enabled 1",
            NavBarSetting.command(other, show = true))
    }

    @Test fun aloneOrAbsent() {
        assertTrue(NavBarSetting.command(bar, show = false)!!.startsWith("settings delete secure"))
        for (none in listOf(null, "", "null")) {
            assertFalse(NavBarSetting.shown(none))
            assertTrue(NavBarSetting.command(none, show = true)!!.contains("'$bar'"))
        }
        assertTrue(NavBarSetting.shown("$other:$bar"))
        // Déjà là : pas en double.
        assertEquals(NavBarSetting.command(null, true), NavBarSetting.command(bar, true))
    }

    @Test fun strangeListIsRefused() {
        assertNull(NavBarSetting.command("x'; reboot; '/y", show = true))
    }
}
