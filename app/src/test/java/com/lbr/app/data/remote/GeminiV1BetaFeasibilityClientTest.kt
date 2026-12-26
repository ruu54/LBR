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
import okio.ByteString.Companion.encodeUtf8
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
        val sentBody = recorded.body.readUtf8()
        assertTrue(sentBody.contains("custom-brain-model"))
        assertTrue("Expected thinking_level=low for non-lite model: $sentBody", sentBody.contains(""""thinking_level":"low""""))
        assertTrue("Expected max_output_tokens=512: $sentBody", sentBody.contains(""""max_output_tokens":512"""))
    }

    @Test
    fun generateReminderScript_omitsThinkingLevelForLiteModel() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"steps":[{"type":"model_output","content":[{"type":"text","text":"{\"spoken_text\":\"Hi\",\"style\":\"warm\"}"}]}]}"""
            )
        )
        val payload = ReminderPolicyEngine.buildPromptPayload(
            PromptInput(CompanionIdentity(), "Superindo", TriggerType.ENTER, "Soap", listOf("soap")),
            PrivacyMode.AI_MINIMAL
        )!!
        val res = client.generateReminderScript(payload, testConfig().copy(brainModel = "gemini-3.5-flash-lite"))
        assertTrue(res.isSuccess)
        val body = server.takeRequest().body.readUtf8()
        assertTrue("Lite model should omit thinking_level: $body", !body.contains("thinking_level"))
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

    @Test
    fun probeHandshake_sendsBidiSetupAndParsesBinarySetupComplete() = runTest {
        var receivedSetup: String? = null

        server.enqueue(
            MockResponse().withWebSocketUpgrade(object : okhttp3.WebSocketListener() {
                override fun onMessage(webSocket: okhttp3.WebSocket, text: String) {
                    receivedSetup = text
                    webSocket.send("""{"setupComplete":{}}""".encodeUtf8())
                }

                override fun onClosing(webSocket: okhttp3.WebSocket, code: Int, reason: String) {
                    webSocket.close(code, reason)
                }
            })
        )

        val wsBaseUrl = server.url("/").toString().replaceFirst("http://", "ws://")
        val cfg = testConfig().copy(
            apiKey = "secret-live-key",
            baseWsUrl = wsBaseUrl,
            liveModel = "gemini-live-1",
            liveVoiceName = "Fola"
        )
        val res = client.probeHandshake(cfg)
        assertTrue("Expected success, got: ${res.exceptionOrNull()}", res.isSuccess)
        val probe = res.getOrThrow()
        assertTrue(probe.connected)
        assertEquals("setupComplete", probe.serverEvent)

        val recorded = server.takeRequest()
        assertEquals(
            "/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent",
            recorded.path
        )
        assertEquals("secret-live-key", recorded.getHeader("x-goog-api-key"))
        val setup = receivedSetup.orEmpty()
        assertTrue("Expected models/ prefix in $setup", setup.contains(""""model":"models/gemini-live-1""""))
        assertTrue("Expected UPPERCASE MINIMAL in $setup", setup.contains(""""thinkingLevel":"MINIMAL""""))
        assertTrue("Expected Fola voice in $setup", setup.contains(""""voiceName":"Fola""""))
    }

    @Test
    fun probeHandshake_failsFastOnCloseAndRedactsApiKey() = runTest {
        server.enqueue(
            MockResponse().withWebSocketUpgrade(object : okhttp3.WebSocketListener() {
                override fun onMessage(webSocket: okhttp3.WebSocket, text: String) {
                    webSocket.close(1007, "Bad setup for secret-live-key")
                }
            })
        )

        val wsBaseUrl = server.url("/").toString().replaceFirst("http://", "ws://")
        val cfg = testConfig().copy(
            apiKey = "secret-live-key",
            baseWsUrl = wsBaseUrl,
            timeoutMs = 5_000L
        )
        val res = client.probeHandshake(cfg)
        assertTrue(res.isFailure)
        val msg = res.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected close code 1007 in '$msg'", msg.contains("1007"))
        assertTrue("Expected key redaction in '$msg'", !msg.contains("secret-live-key"))
        assertTrue("Expected [REDACTED] in '$msg'", msg.contains("[REDACTED]"))
    }
}
