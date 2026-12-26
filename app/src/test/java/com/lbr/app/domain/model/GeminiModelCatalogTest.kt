package com.lbr.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiModelCatalogTest {

    @Test
    fun defaultsExistInCatalog() {
        val defaults = CompanionSettings()
        assertTrue(GeminiModelCatalog.BRAIN_MODELS.any { it.id == defaults.brainModel })
        assertTrue(GeminiModelCatalog.TTS_MODELS.any { it.id == defaults.ttsModel })
        assertTrue(GeminiModelCatalog.LIVE_MODELS.any { it.id == defaults.liveModel })
        assertTrue(GeminiModelCatalog.TTS_VOICES.any { it.id == defaults.ttsVoiceName })
        assertTrue(GeminiModelCatalog.LIVE_VOICES.any { it.id == defaults.liveVoiceName })
    }

    @Test
    fun allCatalogIdsAreUniqueAndNonBlank() {
        val lists = listOf(
            GeminiModelCatalog.BRAIN_MODELS,
            GeminiModelCatalog.TTS_MODELS,
            GeminiModelCatalog.LIVE_MODELS,
            GeminiModelCatalog.TTS_VOICES,
            GeminiModelCatalog.LIVE_VOICES
        )
        lists.forEach { list ->
            assertTrue(list.isNotEmpty())
            assertTrue(list.all { it.id.isNotBlank() && it.label.isNotBlank() })
            assertEquals(list.size, list.map { it.id }.distinct().size)
        }
    }

    @Test
    fun liveCatalogExcludesDuplexAndMatchesVoices() {
        assertFalse(GeminiModelCatalog.LIVE_MODELS.any { it.id == "gemini-live-duplex-1" })
        assertEquals(30, GeminiModelCatalog.TTS_VOICES.size)
        assertEquals("Fola", GeminiModelCatalog.LIVE_VOICES.first().id)
        assertEquals(31, GeminiModelCatalog.LIVE_VOICES.size)
        assertEquals("Firm", GeminiModelCatalog.LIVE_VOICES.first { it.id == "Kore" }.subtitle)
    }

    @Test
    fun findOption_returnsMatchOrFallback() {
        val found = GeminiModelCatalog.findOption(GeminiModelCatalog.BRAIN_MODELS, "gemini-3.8-flash")
        assertEquals("Gemini 3.8 Flash", found.label)

        val fallback = GeminiModelCatalog.findOption(GeminiModelCatalog.BRAIN_MODELS, "custom-model")
        assertEquals("custom-model", fallback.id)
        assertEquals("custom-model", fallback.label)
        assertEquals("Saved value", fallback.subtitle)
    }
}
