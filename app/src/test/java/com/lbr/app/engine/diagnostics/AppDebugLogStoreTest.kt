package com.lbr.app.engine.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppDebugLogStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun sanitize_redactsKeysHeadersBearerAndGps() {
        val raw = """
            Failed call with AIzaSyD1234567890abcdefghijklmnopqr and
            x-goog-api-key: secret-token-12345
            Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig
            User near -7.8255, 110.3285
            Normal error: IllegalStateException at Line 42
        """.trimIndent()

        val clean = AppDebugLogStore.sanitize(raw)

        assertFalse(clean.contains("AIzaSyD1234567890"))
        assertFalse(clean.contains("secret-token-12345"))
        assertFalse(clean.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(clean.contains("-7.8255"))
        assertFalse(clean.contains("110.3285"))
        assertTrue(clean.contains("[REDACTED_KEY]"))
        assertTrue(clean.contains("x-goog-api-key: [REDACTED]"))
        assertTrue(clean.contains("Bearer [REDACTED]"))
        assertTrue(clean.contains("[REDACTED_GPS]"))
        assertTrue(clean.contains("Normal error: IllegalStateException at Line 42"))
    }

    @Test
    fun persistenceCrashReportAndClear_workEndToEnd() {
        val dir = tempFolder.newFolder("logs")
        AppDebugLogStore.initForTest(dir)
        AppDebugLogStore.clearLogs()

        assertFalse(AppDebugLogStore.hasCrashLog.value)
        assertNull(AppDebugLogStore.readCrashLog())

        AppDebugLogStore.i("Avatar", "Picked image scheme=content")
        AppDebugLogStore.e(
            "GeminiLive",
            "Bad response key=AIzaSyTEST1234567890abcdefghijklmno",
            IllegalStateException("AudioTrack released")
        )

        AppDebugLogStore.recordCrashForTest(
            "DefaultDispatcher-worker-1",
            IllegalArgumentException("Key 1 was already used near -7.7956, 110.3695")
        )

        assertTrue(AppDebugLogStore.hasCrashLog.value)
        val crash = AppDebugLogStore.readCrashLog()
        assertNotNull(crash)
        assertTrue(crash!!.contains("IllegalArgumentException"))
        assertTrue(crash.contains("[REDACTED_GPS]"))
        assertFalse(crash.contains("-7.7956"))

        val export = AppDebugLogStore.buildExportReport(
            appVersion = "1.0.2 (6)",
            deviceSummary = "TestPhone Android 16",
            settingsSummary = "privacy=AI_MINIMAL voiceMode=BLUETOOTH_ONLY",
            healthLines = listOf("OK | Fine Location: Granted"),
            deliveryReport = "[12:00:00] Test | NOTIFICATION | DELIVERED | - | ok"
        )

        assertTrue(export.contains("=== SETTINGS SUMMARY (NO SECRETS) ==="))
        assertTrue(export.contains("=== LAST CRASH REPORT ==="))
        assertTrue(export.contains("=== PERSISTENT DEBUG LOG ==="))
        assertTrue(export.contains("Picked image scheme=content"))
        assertTrue(export.contains("AudioTrack released"))
        assertFalse(export.contains("AIzaSyTEST1234567890"))
        assertTrue(export.contains("[REDACTED_KEY]"))

        AppDebugLogStore.clearLogs()
        assertFalse(AppDebugLogStore.hasCrashLog.value)
        assertNull(AppDebugLogStore.readCrashLog())
        assertEquals("", AppDebugLogStore.readDebugLog())
    }
}
