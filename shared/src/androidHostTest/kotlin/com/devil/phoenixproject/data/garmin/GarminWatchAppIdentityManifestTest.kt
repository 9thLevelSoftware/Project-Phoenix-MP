package com.devil.phoenixproject.data.garmin

import com.devil.phoenixproject.testutil.readProjectFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The phone only accepts messages from the watch app it was built for (issue #1391). The
 * phone-side id and the watch manifest must therefore name the same Connect IQ app.
 */
class GarminWatchAppIdentityManifestTest {

    @Test
    fun phoneIdentityMatchesWatchManifest() {
        val manifest = requireNotNull(readProjectFile("garmin/manifest.xml")) { "Missing garmin/manifest.xml" }
        val manifestId = requireNotNull(Regex("""<iq:application\s+id="([0-9a-fA-F-]+)"""").find(manifest)) {
            "garmin/manifest.xml has no iq:application id"
        }.groupValues[1]
        assertEquals(
            GarminWatchAppIdentity.canonical(manifestId),
            GarminWatchAppIdentity.canonical(GarminWatchAppIdentity.APP_UUID),
            "GarminWatchAppIdentity.APP_UUID must name the app in garmin/manifest.xml",
        )
    }

    @Test
    fun appUuidUsesTheDashedFormIosCanParse() {
        // iOS builds IQApp from NSUUID(uuidString:), which accepts only the 8-4-4-4-12 form.
        assertTrue(Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$").matches(GarminWatchAppIdentity.APP_UUID))
    }

    @Test
    fun sdkSpellingsOfTheSameAppMatch() {
        val android = "996EA08A8AF34F9E9702BE9502394C9B" // IQApp(String) normalisation
        val ios = "996EA08A-8AF3-4F9E-9702-BE9502394C9B" // NSUUID.uuidString
        assertTrue(GarminWatchAppIdentity.sameApp(GarminWatchAppIdentity.APP_UUID, android))
        assertTrue(GarminWatchAppIdentity.sameApp(GarminWatchAppIdentity.APP_UUID, ios))
        assertFalse(GarminWatchAppIdentity.sameApp(GarminWatchAppIdentity.APP_UUID, "996EA08A8AF34F9E9702BE9502394C9C"))
        assertFalse(GarminWatchAppIdentity.sameApp(GarminWatchAppIdentity.APP_UUID, null))
        assertFalse(GarminWatchAppIdentity.sameApp(null, null))
        assertFalse(GarminWatchAppIdentity.sameApp("", ""))
    }

    @Test
    fun preferencesDefaultToTheShippedWatchAppAndKeepOverridesSeparate() {
        val prefs = GarminControlPreferences(com.russhwolf.settings.MapSettings())
        assertEquals(GarminWatchAppIdentity.APP_UUID, prefs.watchAppUuid)
        prefs.watchAppUuid = "11111111-2222-3333-4444-555555555555"
        assertEquals("11111111-2222-3333-4444-555555555555", prefs.watchAppUuid)
        prefs.selectedDeviceRef = "watch-1"
        prefs.enabled = true
        prefs.forgetAssociation()
        assertEquals(GarminWatchAppIdentity.APP_UUID, prefs.watchAppUuid, "forgetting clears only the override")
        assertEquals(null, prefs.selectedDeviceRef)
        assertFalse(prefs.enabled)
    }
}
