package com.xnotes.ai

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Usage under the composer and the truncation notice read what each API reports. */
class AiUsageTest {
    private class Fake(val body: String) : HttpURLConnection(URL("https://example.com/v1/chat/completions")) {
        val sent = ByteArrayOutputStream()
        override fun disconnect() {}
        override fun connect() {}
        override fun usingProxy() = false
        override fun getResponseCode() = 200
        override fun getOutputStream() = sent
        override fun getInputStream() = ByteArrayInputStream(body.toByteArray())
    }
    private val user = listOf(AiMessage("user", "q"))

    @Test fun chatStreamReportsUsageAndTruncation() = runBlocking {
        val fake = Fake("""data: {"choices":[{"delta":{"content":"半"},"finish_reason":"length"}]}

data: {"choices":[],"usage":{"prompt_tokens":1000,"completion_tokens":300,"prompt_tokens_details":{"cached_tokens":600},"completion_tokens_details":{"reasoning_tokens":200}}}

data: [DONE]
""")
        val reply = AiConnection { fake }.complete(AiConfig("https://example.com/v1", "m", "k"), user, emptyList(), null, "auto") {}
        assertEquals(AiUsage(1000, 600, 300, 200), reply.usage)
        assertTrue(reply.truncated)
        assertTrue(JSONObject(fake.sent.toString()).getJSONObject("stream_options").getBoolean("include_usage"))
    }

    @Test fun deepSeekCacheHitAndResponsesUsageAreRead() {
        assertEquals(AiUsage(100, 40, 10, 0), AiUsage.fromChat(JSONObject("""{"prompt_tokens":100,"completion_tokens":10,"prompt_cache_hit_tokens":40,"prompt_cache_miss_tokens":60}""")))
        assertNull(AiUsage.fromChat(JSONObject("{}")))
        val a = AiResponses.Assembler(100000)
        a.accept(JSONObject("""{"type":"response.incomplete","response":{"incomplete_details":{"reason":"max_output_tokens"},"usage":{"input_tokens":50,"input_tokens_details":{"cached_tokens":20},"output_tokens":4096,"output_tokens_details":{"reasoning_tokens":4096}}}}""")) { error(it) }
        val reply = a.reply("")
        assertEquals(AiUsage(50, 20, 4096, 4096), reply.usage); assertTrue(reply.truncated)
        assertFalse(AiResponses.request(AiProtocol.request(AiConfig(model = "m"), user), 1000).has("stream_options"))
    }

    @Test fun sumsAndCacheShare() {
        val sum = AiUsage(100, 50, 10) + AiUsage.MISSING + AiUsage(100, 0, 10)
        assertEquals(AiUsage(200, 50, 20, 0, 1), sum)
        assertEquals(25, sum.cacheHitPercent()); assertEquals(220L, sum.total)
        assertNull(AiUsage().cacheHitPercent())
        assertEquals(sum, AiUsage.fromJson(sum.toJson()))
    }
}
