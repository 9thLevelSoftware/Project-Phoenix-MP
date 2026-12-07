package com.devil.phoenixproject.data.garmin

/**
 * Identity of the Phoenix Controls Connect IQ watch app shipped from `garmin/` (issue #1391).
 *
 * The phone accepts watch messages only from this app (native provenance check in
 * [com.devil.phoenixproject.presentation.garmin.GarminSessionController] and both companion
 * transports), so it has to be known to the phone at build time.
 */
object GarminWatchAppIdentity {
    /**
     * The watch app's Connect IQ application id from `garmin/manifest.xml` (`iq:application id`),
     * written in the dashed UUID form both companion SDKs expect: iOS parses it with
     * `NSUUID(uuidString:)`, which rejects the undashed manifest spelling.
     *
     * If store submission ever assigns a different application id, change it here and in the
     * manifest together; `GarminWatchAppIdentityManifestTest` fails while they differ.
     */
    const val APP_UUID: String = "996ea08a-8af3-4f9e-9702-be9502394c9b"

    /**
     * Canonical spelling of a Connect IQ application id: uppercase with dashes and whitespace
     * removed. This is the Android SDK's own normalisation (`IQApp(String)` stores
     * `toUpperCase().replaceAll("[\\s\\-]", "")`), while iOS reports `NSUUID.uuidString`
     * (uppercase, dashed). Ids from either SDK and from configuration compare equal only in
     * this form.
     */
    fun canonical(appId: String): String = appId.filterNot { it == '-' || it.isWhitespace() }.uppercase()

    /** True when both ids are present and name the same Connect IQ app in any SDK spelling. */
    fun sameApp(a: String?, b: String?): Boolean =
        !a.isNullOrBlank() && !b.isNullOrBlank() && canonical(a) == canonical(b)
}
