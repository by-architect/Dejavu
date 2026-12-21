/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.backup

import java.io.File
import mozilla.components.support.test.robolectric.testContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GeckoPrefsTest {
    private val profile: File
        get() = File(testContext.filesDir, "mozilla/abcd1234.default")

    @Before
    fun setUp() {
        File(testContext.filesDir, "mozilla").deleteRecursively()
        File(testContext.filesDir, "dejavu_backup_pending_gecko_prefs.json").delete()
    }

    private fun makeProfile(prefsJs: String?) {
        profile.mkdirs()
        File(testContext.filesDir, "mozilla/profiles.ini").writeText(
            "[General]\nStartWithLastProfile=1\nVersion=2\n\n" +
                "[Profile0]\nName=default\nIsRelative=1\nPath=abcd1234.default\nDefault=1\n",
        )
        if (prefsJs != null) File(profile, "prefs.js").writeText(prefsJs)
    }

    @Test
    fun `prefs js lines of every type are read`() {
        val prefs = PrefsJs.parse(
            """
            // Mozilla User Preferences

            user_pref("browser.ui.zoom.force-user-scalable", true);
            user_pref("layout.css.devPixelsPerPx", "1.25");
            user_pref("network.trr.mode", 3);
            user_pref("some.negative", -42);
            user_pref("general.useragent.override", "Mozilla \"quoted\" \\ back\nslash \x41 \u00e9 é");
            user_pref("javascript.enabled", false);
            not a pref line
            user_pref("broken", );
            """.trimIndent(),
        )
        assertEquals(true, prefs["browser.ui.zoom.force-user-scalable"])
        assertEquals("1.25", prefs["layout.css.devPixelsPerPx"])
        assertEquals(3, prefs["network.trr.mode"])
        assertEquals(-42, prefs["some.negative"])
        assertEquals("Mozilla \"quoted\" \\ back\nslash A é é", prefs["general.useragent.override"])
        assertEquals(false, prefs["javascript.enabled"])
        assertEquals(6, prefs.size)
    }

    @Test
    fun `written lines read back as the same pref`() {
        val values = listOf<Any>(true, false, 0, -7, Int.MAX_VALUE, "", "plain", "a \"b\" \\c\nd\re", "日本語 ✓")
        values.forEachIndexed { index, value ->
            val line = checkNotNull(PrefsJs.line("pref.$index", value))
            assertEquals("pref.$index" to value, PrefsJs.parseLine(line))
        }
        assertNull(PrefsJs.line("long", 1L))
    }

    @Test
    fun `restoring replaces the user's prefs and keeps the ones of this install`() {
        val current = """
            // Mozilla User Preferences

            user_pref("app.update.lastUpdateTime.glean-addons-daily", 1796810281);
            user_pref("browser.ui.zoom.force-user-scalable", false);
            user_pref("extensions.webextensions.uuids", "{\"a\":\"b\"}");
            user_pref("privacy.resistFingerprinting", true);
        """.trimIndent()
        val restored = PrefsJs.replaceUserPrefs(
            current,
            mapOf(
                "javascript.enabled" to false,
                "browser.ui.zoom.force-user-scalable" to true,
                "app.update.lastUpdateTime.glean-addons-daily" to 1,
            ),
            GeckoPrefs::isDeviceKey,
        )
        val prefs = PrefsJs.parse(restored)
        assertEquals(1796810281, prefs["app.update.lastUpdateTime.glean-addons-daily"])
        assertEquals("{\"a\":\"b\"}", prefs["extensions.webextensions.uuids"])
        assertEquals(true, prefs["browser.ui.zoom.force-user-scalable"])
        assertEquals(false, prefs["javascript.enabled"])
        assertFalse(prefs.containsKey("privacy.resistFingerprinting"))
        assertTrue(restored.startsWith("// Mozilla User Preferences"))
    }

    @Test
    fun `a missing prefs js gets the header Gecko writes`() {
        val restored = PrefsJs.replaceUserPrefs("", mapOf("a.b" to 1), GeckoPrefs::isDeviceKey)
        assertTrue(restored.startsWith("// Mozilla User Preferences"))
        assertEquals(mapOf("a.b" to 1), PrefsJs.parse(restored))
    }

    @Test
    fun `what Gecko keeps about this install is left out`() {
        listOf(
            "app.update.lastUpdateTime.xpi-signature-verification",
            "browser.safebrowsing.provider.google5.lastupdatetime",
            "browser.safebrowsing.provider.mozilla.nextupdatetime",
            "captchadetection.lastSubmission",
            "extensions.webextensions.uuids",
            "extensions.lastAppBuildId",
            "extensions.webextensions.ExtensionStorageIDB.migrated.uBlock0@raymondhill.net",
            "gecko.handlerService.defaultHandlersVersion",
            "gfx-shader-check.device-id",
            "gfxinfo.cache.11.value",
            "idle.lastDailyNotification",
            "media.gmp.storage.version.observed",
            "network.cookie.CHIPS.lastMigrateDatabase",
            "pdfjs.migrationVersion",
            "privacy.purge_trackers.last_purge",
            "privacy.purge_trackers.date_in_cookie_database",
            "privacy.bounceTrackingProtection.hasMigratedUserActivationData",
            "services.settings.main.cfr.last_check",
            "services.sync.username",
            "identity.fxaccounts.account.device.name",
            "dom.push.userAgentID",
            "toolkit.telemetry.cachedClientID",
            "toolkit.startup.last_success",
            "nimbus.rollouts.enabled",
            "storage.vacuum.last.index",
            "browser.search.region",
        ).forEach { assertTrue(it, GeckoPrefs.isDeviceKey(it)) }
    }

    @Test
    fun `prefs the user changes in about config are kept`() {
        listOf(
            "browser.ui.zoom.force-user-scalable",
            "privacy.resistFingerprinting",
            "privacy.trackingprotection.allow_list.baseline.enabled",
            "network.trr.mode",
            "network.http.speculative-parallel-limit",
            "media.autoplay.default",
            "general.useragent.override",
            "intl.accept_languages",
            "javascript.enabled",
            "layout.css.devPixelsPerPx",
            "dom.webgpu.enabled",
            "extensions.webextensions.restrictedDomains",
        ).forEach { assertFalse(it, GeckoPrefs.isDeviceKey(it)) }
    }

    @Test
    fun `the profile folder is the default one of profiles ini`() {
        assertNull(GeckoPrefs.profileDir(testContext))
        makeProfile(prefsJs = null)
        assertEquals(profile.canonicalPath, GeckoPrefs.profileDir(testContext)?.canonicalPath)
    }

    @Test
    fun `reading leaves out what belongs to this install`() {
        makeProfile(
            "user_pref(\"app.update.lastUpdateTime.a\", 1);\n" +
                "user_pref(\"javascript.enabled\", false);\n" +
                "user_pref(\"services.settings.last_etag\", \"1\");\n",
        )
        assertEquals(mapOf("javascript.enabled" to false), GeckoPrefs.read(testContext))
    }

    @Test
    fun `push settings restore without copying a device identifier`() {
        makeProfile(
            "user_pref(\"dom.push.enabled\", false);\n" +
                "user_pref(\"dom.push.connection.enabled\", false);\n" +
                "user_pref(\"dom.push.userAgentID\", \"source\");\n",
        )
        val saved = GeckoPrefs.read(testContext)
        assertEquals(mapOf("dom.push.enabled" to false, "dom.push.connection.enabled" to false), saved)

        makeProfile("user_pref(\"dom.push.userAgentID\", \"destination\");\n")
        GeckoPrefs.restoreAtNextStart(testContext, saved)
        GeckoPrefs.applyPending(testContext)
        assertEquals(saved, GeckoPrefs.read(testContext))
        val prefs = PrefsJs.parse(File(profile, "prefs.js").readText())
        assertEquals("destination", prefs["dom.push.userAgentID"])
    }

    @Test
    fun `a failed write keeps the current preferences and retries at the next start`() {
        makeProfile("user_pref(\"javascript.enabled\", true);\n")
        val blocked = File(profile, "prefs.js.part")
        assertTrue(blocked.mkdir())
        GeckoPrefs.restoreAtNextStart(testContext, mapOf("javascript.enabled" to false))
        GeckoPrefs.applyPending(testContext)
        assertEquals(true, GeckoPrefs.read(testContext)["javascript.enabled"])

        assertTrue(blocked.delete())
        GeckoPrefs.applyPending(testContext)
        assertEquals(false, GeckoPrefs.read(testContext)["javascript.enabled"])
    }

    @Test
    fun `a failed rename never deletes the destination or consumes the pending restore`() {
        makeProfile(null)
        val blocked = File(profile, "prefs.js")
        assertTrue(blocked.mkdir())
        GeckoPrefs.restoreAtNextStart(testContext, mapOf("javascript.enabled" to false))
        GeckoPrefs.applyPending(testContext)
        assertTrue(blocked.isDirectory)

        assertTrue(blocked.delete())
        GeckoPrefs.applyPending(testContext)
        assertEquals(false, GeckoPrefs.read(testContext)["javascript.enabled"])
    }

    @Test
    fun `restored prefs go into prefs js at the next start`() {
        makeProfile(
            "user_pref(\"app.update.lastUpdateTime.a\", 1);\n" +
                "user_pref(\"privacy.resistFingerprinting\", true);\n",
        )
        GeckoPrefs.restoreAtNextStart(
            testContext,
            mapOf("javascript.enabled" to false, "network.trr.mode" to 3, "general.useragent.override" to "x\"y"),
        )
        // Until Dejavu starts again, prefs.js is Gecko's own.
        assertEquals(true, GeckoPrefs.read(testContext)["privacy.resistFingerprinting"])

        GeckoPrefs.applyPending(testContext)

        val prefs = PrefsJs.parse(File(profile, "prefs.js").readText())
        assertEquals(
            mapOf(
                "app.update.lastUpdateTime.a" to 1,
                "general.useragent.override" to "x\"y",
                "javascript.enabled" to false,
                "network.trr.mode" to 3,
            ),
            prefs,
        )
        assertFalse(File(testContext.filesDir, "dejavu_backup_pending_gecko_prefs.json").exists())
    }

    @Test
    fun `restored prefs wait while Gecko has no profile yet`() {
        GeckoPrefs.restoreAtNextStart(testContext, mapOf("javascript.enabled" to false))
        GeckoPrefs.applyPending(testContext)
        assertTrue(File(testContext.filesDir, "dejavu_backup_pending_gecko_prefs.json").exists())

        makeProfile(prefsJs = null)
        GeckoPrefs.applyPending(testContext)
        assertEquals(mapOf("javascript.enabled" to false), GeckoPrefs.read(testContext))
    }
}
