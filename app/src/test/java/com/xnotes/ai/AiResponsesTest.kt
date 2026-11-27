package com.xnotes.ai

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** OpenAI's own API goes through Responses, so a reasoning model keeps its thinking across tool rounds. */
class AiResponsesTest {
    private class Fake(val status: Int, val body: String) : HttpURLConnection(URL("https://api.openai.com/v1/responses")) {
        val sent = ByteArrayOutputStream()
        override fun disconnect() {}
        override fun connect() {}
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getOutputStream() = sent
        override fun getInputStream() = ByteArrayInputStream(body.toByteArray())
        override fun getErrorStream() = ByteArrayInputStream(body.toByteArray())
    }

    private fun sse(vararg events: String) = events.joinToString("") { "event: x\ndata: $it\n\n" }
    private val config = AiConfig("https://api.openai.com/v1", "gpt-5.5", "sk-test-0123456789", effort = "high", maxTokens = 8000)

    @Test fun autoPicksResponsesForOpenAiOnly() {
        assertEquals(AiApi.RESPONSES, AiApi.resolve(AiApi.AUTO, "https://api.openai.com/v1"))
        assertEquals(AiApi.CHAT, AiApi.resolve(AiApi.AUTO, "https://relay.example.com/v1"))
        assertEquals(AiApi.RESPONSES, AiApi.resolve(AiApi.RESPONSES, "https://relay.example.com/v1"))
        assertEquals(AiApi.CHAT, AiApi.resolve(AiApi.CHAT, "https://api.openai.com/v1"))
        assertEquals("https://relay.example.com/v1/responses", AiProtocol.endpoint(config.copy(url = "https://relay.example.com/v1/responses/", api = AiApi.RESPONSES)))
        assertEquals("https://relay.example.com/v1/models", AiProtocol.modelsEndpoint("https://relay.example.com/v1/responses"))
        val routed = AiConfig(providers = listOf(AiProvider("p", url = "https://relay.example.com/v1", key = "k", models = listOf("m"), api = AiApi.RESPONSES))).route("p", "m")
        assertEquals(AiApi.RESPONSES, routed.api())
    }

    @Test fun toolRoundCarriesEncryptedReasoningBack() = runBlocking {
        val reasoning = """{"type":"reasoning","id":"rs_1","summary":[],"encrypted_content":"enc"}"""
        val first = Fake(200, sse(
            """{"type":"response.created","response":{"error":null}}""",
            """{"type":"response.output_item.done","item":$reasoning}""",
            """{"type":"response.output_item.done","item":{"type":"function_call","id":"fc_1","call_id":"call_1","name":"pdf_read","arguments":"{\"page\":1}","status":"completed"}}""",
            """{"type":"response.completed","response":{}}"""))
        val second = Fake(200, sse(
            """{"type":"response.output_text.delta","delta":"第一页"}""",
            """{"type":"response.output_text.delta","delta":"讲的是…"}""",
            """{"type":"response.completed","response":{}}"""))
        val queue = ArrayDeque(listOf(first, second))
        val client = AiConnection { queue.removeFirst() }
        val user = listOf(AiMessage("user", "总结", images = listOf("AAAA")))
        val reply = client.complete(config, user, emptyList(), AiPdfTools.definitions(), "auto") {}
        assertEquals(listOf(AiToolCall("call_1", "pdf_read", """{"page":1}""")), reply.calls)

        val body = JSONObject(first.sent.toString())
        assertEquals(false, body.getBoolean("store"))
        assertEquals("high", body.getJSONObject("reasoning").getString("effort"))
        assertEquals("reasoning.encrypted_content", body.getJSONArray("include").getString(0))
        assertEquals(8000, body.getInt("max_output_tokens"))
        assertFalse(body.has("messages") || body.has("reasoning_effort") || body.has("max_completion_tokens"))
        assertEquals("pdf_read", body.getJSONArray("tools").getJSONObject(0).getString("name"))
        val question = body.getJSONArray("input").let { it.getJSONObject(it.length() - 1) }
        assertEquals("input_text", question.getJSONArray("content").getJSONObject(0).getString("type"))
        assertEquals("data:image/png;base64,AAAA", question.getJSONArray("content").getJSONObject(1).getString("image_url"))

        val tail = AiWebTools.handback(reply) + JSONObject().put("role", "tool").put("tool_call_id", "call_1").put("content", "页一文字")
        val text = StringBuilder()
        val answer = client.complete(config, user, tail, AiPdfTools.definitions(), "auto") { text.append(it) }
        assertEquals("第一页讲的是…", text.toString()); assertEquals("第一页讲的是…", answer.content)
        val input = JSONObject(second.sent.toString()).getJSONArray("input")
        val n = input.length()
        assertEquals("enc", input.getJSONObject(n - 3).getString("encrypted_content"))
        assertEquals("call_1", input.getJSONObject(n - 2).getString("call_id"))
        assertEquals("function_call", input.getJSONObject(n - 2).getString("type"))
        assertEquals(JSONObject().put("type", "function_call_output").put("call_id", "call_1").put("output", "页一文字").toString(), input.getJSONObject(n - 1).toString())
    }

    @Test fun streamErrorIsShownAndRefusedThinkingFallsBack() = runBlocking {
        val failed = Fake(200, sse("""{"type":"response.failed","response":{"error":{"code":"server_error","message":"出错了"}}}"""))
        val e = runCatching { AiConnection { failed }.complete(config, listOf(AiMessage("user", "q")), emptyList(), null, "auto") {} }.exceptionOrNull()
        assertTrue(e?.message.orEmpty().contains("出错了"))

        val refused = Fake(400, """{"error":{"message":"Unsupported parameter: 'reasoning.effort' is not supported with this model.","param":"reasoning.effort"}}""")
        val ok = Fake(200, sse("""{"type":"response.output_text.delta","delta":"好"}""", """{"type":"response.completed","response":{}}"""))
        val queue = ArrayDeque(listOf(refused, ok))
        val reply = AiConnection { queue.removeFirst() }.complete(config.copy(model = "gpt-4o"), listOf(AiMessage("user", "q")), emptyList(), null, "auto") {}
        assertEquals("好", reply.content); assertTrue(reply.thinkingDropped)
        assertFalse(JSONObject(ok.sent.toString()).has("reasoning"))
    }

    @Test fun streamWithoutCompletionEndsEarly() {
        val cut = Fake(200, sse("""{"type":"response.output_text.delta","delta":"半"}"""))
        val e = runCatching { runBlocking { AiConnection { cut }.complete(config, listOf(AiMessage("user", "q")), emptyList(), null, "auto") {} } }.exceptionOrNull()
        assertEquals(AiText.t(AiMsg.CONNECTION_ENDED_EARLY), e?.message)
    }

    @Test fun providerApiIsSavedAndRead() {
        val p = AiProvider("p", url = "https://relay.example.com/v1", key = "k", models = listOf("m"), api = AiApi.RESPONSES)
        assertEquals(AiApi.RESPONSES, AiConfigFile.readProvider(AiConfigFile.providerJson(p, forStorage = true), "p").api)
        assertEquals(AiApi.AUTO, AiConfigFile.readProvider(JSONObject().put("key", "k"), "p").api)
        assertThrows(IllegalArgumentException::class.java) { AiConfigStore.validateProvider(p.copy(api = "anthropic")) }
    }
}
