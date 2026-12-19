package com.connor.health.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The settings bundle: parse (format, app-id rejection, scalar
 * coercion), apply through the same store the settings page uses
 * (the password encrypted at rest, surviving a rebuild), and the
 * field-to-section map the summary and the probe are driven from.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SettingsImportTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun clearPrefs() {
        context.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun store() = SettingsStore(context, PlainCipher())

    private fun bundle(fields: String, appId: String = SettingsImport.APP_ID) = """
        {"appId": "$appId", "formatVersion": 1, "fields": {$fields}}
    """.trimIndent()

    @Test
    fun parseValidBundle() {
        val parsed = SettingsImport.parse(
            bundle("\"Server URL\": \"https://db.example.com\", \"Database prefix\": \"health-\"")
        )
        assertEquals(SettingsImport.APP_ID, parsed.appId)
        assertEquals(1, parsed.formatVersion)
        assertEquals("https://db.example.com", parsed.fields["Server URL"])
        assertEquals("health-", parsed.fields["Database prefix"])
    }

    @Test
    fun wrongAppIsRejectedByName() {
        try {
            SettingsImport.parse(
                bundle("\"Server URL\": \"x\"", appId = "com.connor.notes")
            )
            fail("expected WrongAppException")
        } catch (e: WrongAppException) {
            assertEquals("com.connor.notes", e.bundleAppId)
            assertTrue(e.message!!.contains("com.connor.notes"))
        }
    }

    @Test
    fun malformedAndUnversionedFilesAreRefused() {
        for (text in listOf(
            "not json at all",
            "{\"fields\": {}}",
            "{\"appId\": \"${SettingsImport.APP_ID}\"}",
            "{\"appId\": \"${SettingsImport.APP_ID}\", \"formatVersion\": 2, \"fields\": {}}",
            "{\"appId\": \"${SettingsImport.APP_ID}\", \"formatVersion\": 1}",
            "{\"appId\": \"${SettingsImport.APP_ID}\", \"formatVersion\": 1, " +
                "\"fields\": {\"Password\": {\"nested\": true}}}",
        )) {
            try {
                SettingsImport.parse(text)
                fail("expected InvalidBundleException for: $text")
            } catch (expected: InvalidBundleException) {
                // one of the six malformed shapes above
            } catch (wrong: WrongAppException) {
                fail("wrong-app rejection must not fire for: $text")
            }
        }
    }

    @Test
    fun applyWritesTheSameStoreTheSettingsPageUses(): Unit = runBlocking {
        val s = store()
        val parsed = SettingsImport.parse(
            bundle(
                "\"Server URL\": \"https://db.example.com\"," +
                    "\"Database prefix\": \"health-\"," +
                    "\"Username\": \"health-app\"," +
                    "\"Password\": \"pw-123\"," +
                    "\"futureField\": \"ignored\""
            )
        )
        val applied = SettingsImport.apply(parsed, s)
        assertEquals(
            listOf("Server URL", "Database prefix", "Username", "Password"),
            applied,
        )
        assertEquals("https://db.example.com", s.couchUrl.value)
        assertEquals("health-", s.dbPrefix.value)
        assertEquals("health-app", s.couchUser.value)
        assertEquals("pw-123", s.couchPassword.value)
        assertTrue(s.configured.value)
    }

    @Test
    fun importedPasswordSurvivesARebuild(): Unit = runBlocking {
        val parsed = SettingsImport.parse(bundle("\"Password\": \"pw-123\""))
        SettingsImport.apply(parsed, store())
        assertEquals("pw-123", store().couchPassword.value)
    }

    @Test
    fun fieldSectionsCoverEveryKnownField() {
        assertEquals(
            setOf("Server URL", "Database prefix", "Username", "Password"),
            SettingsImport.FIELD_SECTIONS.keys,
        )
        assertEquals(
            setOf("CouchDB connection"),
            SettingsImport.FIELD_SECTIONS.values.toSet(),
        )
    }
}
