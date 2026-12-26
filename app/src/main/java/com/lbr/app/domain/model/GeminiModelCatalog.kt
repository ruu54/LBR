package com.lbr.app.domain.model

data class PickerOption(
    val id: String,
    val label: String,
    val subtitle: String
)

/**
 * Curated catalog of verified Gemini models and prebuilt voices for tap-to-pick Settings UI.
 * Excludes models incompatible with BidiGenerateContent (e.g. gemini-live-duplex-1).
 */
object GeminiModelCatalog {

    val BRAIN_MODELS: List<PickerOption> = listOf(
        PickerOption("gemini-3.8-flash", "Gemini 3.8 Flash", "Recommended · Fast, rich creative reminders"),
        PickerOption("gemini-helium", "Gemini Helium", "Fast, token-efficient everyday default"),
        PickerOption("gemini-4-hydrogen", "Gemini 4 Hydrogen", "Fast general-purpose reasoning"),
        PickerOption("gemini-4-neon", "Gemini 4 Neon", "Frontier intelligence, fast completion"),
        PickerOption("gemini-4-carbon", "Gemini 4 Carbon", "Deepest reasoning model"),
        PickerOption("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite", "Lowest cost & ultra-fast"),
        PickerOption("gemini-3.1-flash-lite", "Gemini 3.1 Flash-Lite", "Lightweight & budget-friendly")
    )

    val TTS_MODELS: List<PickerOption> = listOf(
        PickerOption("gemini-3.8-flash-tts", "Gemini 3.8 Flash TTS", "Recommended · Expressive studio-grade voice"),
        PickerOption("gemini-3.8-flash-lite-tts", "Gemini 3.8 Flash-Lite TTS", "Faster & lower-cost voice synthesis")
    )

    val LIVE_MODELS: List<PickerOption> = listOf(
        PickerOption("gemini-live-1", "Gemini Live 1", "Recommended · 70+ languages, natural barge-in"),
        PickerOption("gemini-4-live", "Gemini 4 Live", "Stable 70+ language Live voice model")
    )

    val TTS_VOICES: List<PickerOption> = listOf(
        PickerOption("Kore", "Kore", "Firm · Default TTS voice"),
        PickerOption("Aoede", "Aoede", "Breezy"),
        PickerOption("Zephyr", "Zephyr", "Bright"),
        PickerOption("Leda", "Leda", "Youthful"),
        PickerOption("Sulafat", "Sulafat", "Warm"),
        PickerOption("Achernar", "Achernar", "Soft"),
        PickerOption("Vindemiatrix", "Vindemiatrix", "Gentle"),
        PickerOption("Callirrhoe", "Callirrhoe", "Easy-going"),
        PickerOption("Puck", "Puck", "Upbeat"),
        PickerOption("Achird", "Achird", "Friendly"),
        PickerOption("Sadachbia", "Sadachbia", "Lively"),
        PickerOption("Despina", "Despina", "Smooth"),
        PickerOption("Algieba", "Algieba", "Smooth"),
        PickerOption("Erinome", "Erinome", "Clear"),
        PickerOption("Iapetus", "Iapetus", "Clear"),
        PickerOption("Laomedeia", "Laomedeia", "Upbeat"),
        PickerOption("Autonoe", "Autonoe", "Bright"),
        PickerOption("Enceladus", "Enceladus", "Breathy"),
        PickerOption("Umbriel", "Umbriel", "Easy-going"),
        PickerOption("Charon", "Charon", "Informative"),
        PickerOption("Fenrir", "Fenrir", "Excitable"),
        PickerOption("Orus", "Orus", "Firm"),
        PickerOption("Alnilam", "Alnilam", "Firm"),
        PickerOption("Algenib", "Algenib", "Gravelly"),
        PickerOption("Rasalgethi", "Rasalgethi", "Informative"),
        PickerOption("Schedar", "Schedar", "Even"),
        PickerOption("Gacrux", "Gacrux", "Mature"),
        PickerOption("Pulcherrima", "Pulcherrima", "Forward"),
        PickerOption("Zubenelgenubi", "Zubenelgenubi", "Casual"),
        PickerOption("Sadaltager", "Sadaltager", "Knowledgeable")
    )

    val LIVE_VOICES: List<PickerOption> = listOf(
        PickerOption("Fola", "Fola", "Balanced & natural · Default Live voice")
    ) + TTS_VOICES.map { opt ->
        if (opt.id == "Kore") opt.copy(subtitle = "Firm") else opt
    }

    fun findOption(options: List<PickerOption>, id: String): PickerOption {
        return options.firstOrNull { it.id == id }
            ?: PickerOption(
                id = id,
                label = id.ifBlank { "Not set" },
                subtitle = "Saved value"
            )
    }
}
