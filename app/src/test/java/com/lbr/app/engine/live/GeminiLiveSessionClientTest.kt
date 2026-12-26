package com.lbr.app.engine.live

import com.lbr.app.data.local.prefs.InMemorySettingsStore
import com.lbr.app.domain.command.AppCommandExecutor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class GeminiLiveSessionClientTest {

    private fun createClient(store: InMemorySettingsStore = InMemorySettingsStore()): GeminiLiveSessionClient {
        return GeminiLiveSessionClient(
            okHttpClient = OkHttpClient(),
            commandExecutor = AppCommandExecutor(store),
            onConfirmSaveDraft = { "Saved ${it.title}" }
        )
    }

    @Test
    fun rapidTranscriptionsAudioAndInterrupt_mergeCleanlyWithUniqueIds() = runTest {
        val client = createClient()
        val audioChunks = mutableListOf<ByteArray>()
        var interruptedCount = 0

        val rawPcm = byteArrayOf(10, 20, 30, 40, 50, 60)
        val b64WithNewline = Base64.getEncoder().encodeToString(rawPcm) + "\n"

        client.processServerMessage(
            raw = """{"serverContent":{"inputTranscription":{"text":"Hai "}}}""",
            apiKey = "fake",
            onAudioChunk = { audioChunks.add(it) },
            onInterruptAudio = { interruptedCount++ },
            onSendToolResponse = {}
        )
        client.processServerMessage(
            raw = """{"serverContent":{"inputTranscription":{"text":"Yui"}}}""",
            apiKey = "fake",
            onAudioChunk = { audioChunks.add(it) },
            onInterruptAudio = { interruptedCount++ },
            onSendToolResponse = {}
        )
        client.processServerMessage(
            raw = """{"serverContent":{"outputTranscription":{"text":"Halo "}}}""",
            apiKey = "fake",
            onAudioChunk = { audioChunks.add(it) },
            onInterruptAudio = { interruptedCount++ },
            onSendToolResponse = {}
        )
        client.processServerMessage(
            raw = """{"serverContent":{"outputTranscription":{"text":"Ruu!"},"modelTurn":{"parts":[{"inlineData":{"mimeType":"audio/pcm;rate=24000","data":"${b64WithNewline.replace("\n", "\\n")}"}}]}}}""",
            apiKey = "fake",
            onAudioChunk = { audioChunks.add(it) },
            onInterruptAudio = { interruptedCount++ },
            onSendToolResponse = {}
        )
        client.processServerMessage(
            raw = """{"serverContent":{"turnComplete":true}}""",
            apiKey = "fake",
            onAudioChunk = { audioChunks.add(it) },
            onInterruptAudio = { interruptedCount++ },
            onSendToolResponse = {}
        )
        client.processServerMessage(
            raw = """{"serverContent":{"outputTranscription":{"text":"Ada yang lain?"}}}""",
            apiKey = "fake",
            onAudioChunk = { audioChunks.add(it) },
            onInterruptAudio = { interruptedCount++ },
            onSendToolResponse = {}
        )
        client.processServerMessage(
            raw = """{"serverContent":{"interrupted":true}}""",
            apiKey = "fake",
            onAudioChunk = { audioChunks.add(it) },
            onInterruptAudio = { interruptedCount++ },
            onSendToolResponse = {}
        )

        val lines = client.transcript.value
        assertEquals(3, lines.size)
        assertEquals(lines.size, lines.map { it.id }.distinct().size)
        assertEquals("You", lines[0].speaker)
        assertEquals("Hai Yui", lines[0].text)
        assertEquals("Companion", lines[1].speaker)
        assertEquals("Halo Ruu!", lines[1].text)
        assertEquals("Companion", lines[2].speaker)
        assertEquals("Ada yang lain?", lines[2].text)

        assertEquals(1, audioChunks.size)
        assertTrue(rawPcm.contentEquals(audioChunks.first()))
        assertEquals(1, interruptedCount)
    }

    @Test
    fun malformedFrames_neverThrow() = runTest {
        val client = createClient()
        val badFrames = listOf(
            "not json at all",
            "[]",
            "null",
            """{"serverContent":"unexpected"}""",
            """{"serverContent":{"modelTurn":{"parts":[null,42,{"inlineData":"bad"},{"inlineData":{"data":"!!!not-base64!!!"}}]}}}""",
            """{"toolCall":{"functionCalls":null}}""",
            """{"toolCall":{"functionCalls":["oops",{"id":1,"name":"set_radius","args":"bad"}]}}"""
        )
        for (frame in badFrames) {
            client.processServerMessage(
                raw = frame,
                apiKey = "secret-key",
                onAudioChunk = {},
                onInterruptAudio = {},
                onSendToolResponse = {}
            )
        }
        assertTrue(client.transcript.value.isEmpty() || client.transcript.value.map { it.id }.distinct().size == client.transcript.value.size)
    }

    @Test
    fun toolCall_acceptsFloatRadiusAndEmitsToolResponse() = runTest {
        val store = InMemorySettingsStore()
        val client = createClient(store)
        val responses = mutableListOf<String>()

        client.processServerMessage(
            raw = """
                {
                  "toolCall": {
                    "functionCalls": [
                      {
                        "id": "call-1",
                        "name": "set_radius",
                        "args": { "outer_meters": 700.0, "inner_meters": "250" }
                      },
                      {
                        "id": "call-2",
                        "name": "set_companion_identity",
                        "args": { "companion_name": "Yui", "vibe": "Warm friend" }
                      }
                    ]
                  }
                }
            """.trimIndent(),
            apiKey = "fake",
            onAudioChunk = {},
            onInterruptAudio = {},
            onSendToolResponse = { responses.add(it) }
        )

        val updated = store.settings.first()
        assertEquals(700, updated.defaultOuterRadiusMeters)
        assertEquals(250, updated.defaultInnerRadiusMeters)
        assertEquals("Yui", updated.identity.companionName)
        assertEquals("Warm friend", updated.identity.vibe)

        assertEquals(1, responses.size)
        val root = Json.parseToJsonElement(responses.first()).jsonObject
        val fnResponses = root["toolResponse"]!!.jsonObject["functionResponses"]!!.jsonArray
        assertEquals(2, fnResponses.size)
        assertEquals("call-1", fnResponses[0].jsonObject["id"]!!.jsonPrimitive.content)
        assertFalse(responses.first().contains("fake"))
    }
}
