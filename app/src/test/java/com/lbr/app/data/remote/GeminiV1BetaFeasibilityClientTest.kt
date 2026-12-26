package com.lbr.app.data.remote

import com.lbr.app.domain.model.CompanionIdentity
import com.lbr.app.domain.model.PrivacyMode
import com.lbr.app.domain.model.PromptInput
import com.lbr.app.domain.model.TriggerType
import com.lbr.app.domain.policy.ReminderPolicyEngine
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64

class GeminiV1BetaFeasibilityClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: GeminiV1BetaFeasibilityClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = GeminiV1BetaFeasibilityClient()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun testConfig() = ProviderConfig(
        apiKey = "test-key",
        baseHttpUrl = server.url("/").toString(),
        brainModel = "custom-brain-model",
        ttsModel = "custom-tts-model",
        voiceName = "Kore"
    )

    @Test
    fun generateReminderScript_parsesStructuredJsonAndUsesConfiguredModel() = runTest {
        val responseBody = """
            {
              "steps": [
                {
                  "type": "model_output",
                  "content": [
                    {
                      "type": "text",
                      "text": "{\"spoken_text\":\"Eh Ruu, jangan lupa sabun di Superindo ya!\",\"style\":\"warm and casual\"}"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(responseBody))

        val payload = ReminderPolicyEngine.buildPromptPayload(
            PromptInput(
                identity = CompanionIdentity(),
                placeName = "Superindo",
                triggerType = TriggerType.ENTER,
                taskTitle = "Sabun",
                uncheckedItems = listOf("sabun")
            ),
            PrivacyMode.AI_MINIMAL
        )!!

        val res = client.generateReminderScript(payload, testConfig())
        assertTrue(res.isSuccess)
        val script = res.getOrThrow()
        assertEquals("Eh Ruu, jangan lupa sabun di Superindo ya!", script.spokenText)
        assertEquals("warm and casual", script.style)

        val recorded = server.takeRequest()
        assertEquals("/v1beta/interactions", recorded.path)
        assertEquals("test-key", recorded.getHeader("x-goog-api-key"))
        assertTrue(recorded.body.readUtf8().contains("custom-brain-model"))
    }

    @Test
    fun synthesizeEscapePlanWav_decodesBase64Wav() = runTest {
        val fakeWav = "RIFFtestWAVEdata123456".toByteArray()
        val b64 = Base64.getEncoder().encodeToString(fakeWav)
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {"steps":[{"type":"model_output","content":[{"type":"audio","mime_type":"audio/wav","data":"$b64"}]}]}
                """.trimIndent()
            )
        )

        val res = client.synthesizeEscapePlanWav("Sabun di Superindo!", "brief", testConfig())
        assertTrue(res.isSuccess)
        assertArrayEquals(fakeWav, res.getOrThrow().wavBytes)

        val recorded = server.takeRequest()
        val body = recorded.body.readUtf8()
        assertTrue(body.contains("custom-tts-model"))
        assertTrue(body.contains("audio/wav"))
    }

    @Test
    fun streamPcm_parsesSseChunksAndRecordsTtfa() = runTest {
        val c1 = byteArrayOf(1, 2, 3, 4)
        val c2 = byteArrayOf(5, 6, 7, 8)
        val sse = buildString {
            appendLine("event: step.delta")
            appendLine("""data: {"event_type":"step.delta","delta":{"type":"audio","data":"${Base64.getEncoder().encodeToString(c1)}"}}""")
            appendLine()
            appendLine("event: step.delta")
            appendLine("""data: {"event_type":"step.delta","delta":{"type":"audio","data":"${Base64.getEncoder().encodeToString(c2)}"}}""")
            appendLine()
            appendLine("data: [DONE]")
        }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sse)
        )

        val received = mutableListOf<ByteArray>()
        val res = client.streamPcm("Halo Ruu", "friendly", testConfig()) { chunk ->
            received.add(chunk)
        }
        assertTrue(res.isSuccess)
        val stats = res.getOrThrow()
        assertEquals(2, stats.chunkCount)
        assertEquals(8, stats.totalBytes)
        assertNotNull(stats.timeToFirstAudioMs)
        assertArrayEquals(c1, received[0])
        assertArrayEquals(c2, received[1])
    }
}
