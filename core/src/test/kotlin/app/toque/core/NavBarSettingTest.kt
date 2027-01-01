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

    @Test fun forcedClosedThenBack() {
        val off = NavBarSetting.force(bar, null, installed = true, show = false)!!
        for (part in listOf("settings delete secure", "pm disable-user --user 0 nu.nav.bar", "policy_control 'immersive.navigation=*'")) assertTrue(part, part in off)
        val on = NavBarSetting.force(null, NavBarSetting.POLICY, installed = true, show = true)!!
        assertTrue(on.indexOf("pm enable nu.nav.bar") in 0 until on.indexOf("'$bar'"))
        assertTrue("settings delete global policy_control" in on)
        // Réglage d'une autre appli : pas touché. Barre d'Android seule : pas de nu.nav.bar.
        assertFalse("policy_control" in NavBarSetting.force(bar, "immersive.full=x", true, false)!!)
        assertFalse("nu.nav.bar" in NavBarSetting.force(null, null, false, false)!!)
        assertNull(NavBarSetting.force("x'; reboot; '/y", null, true, false))
    }

    @Test fun strangeListIsRefused() {
        assertNull(NavBarSetting.command("x'; reboot; '/y", show = true))
    }
}
