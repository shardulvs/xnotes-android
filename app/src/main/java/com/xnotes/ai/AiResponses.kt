package com.xnotes.ai

import java.net.URI
import org.json.JSONArray
import org.json.JSONObject

object AiApi {
    const val AUTO = "auto"
    const val CHAT = "chat"
    const val RESPONSES = "responses"
    val ALL = listOf(AUTO, CHAT, RESPONSES)

    fun resolve(api: String, url: String): String {
        if (api != AUTO) return api
        val host = runCatching { URI(url.trim()).host.orEmpty().lowercase() }.getOrDefault("")
        return if (host == "api.openai.com") RESPONSES else CHAT
    }
}

object AiResponses {
    fun request(chat: JSONObject, maxTokens: Int): JSONObject {
        val body = JSONObject().put("model", chat.getString("model")).put("stream", true).put("store", false)
            .put("max_output_tokens", maxTokens).put("input", input(chat.getJSONArray("messages")))
        for (key in chat.keys()) when (key) {
            "model", "stream", "stream_options", "messages", "max_tokens", "max_completion_tokens" -> {}
            "reasoning_effort" -> body.put("reasoning", JSONObject().put("effort", chat.get(key)))
            "tools" -> body.put("tools", tools(chat.getJSONArray(key)))
            else -> body.put(key, chat.get(key))
        }
        if (body.has("reasoning")) body.put("include", JSONArray().put("reasoning.encrypted_content"))
        return body
    }

    fun sentKeys(sent: Set<String>): Set<String> = if ("reasoning_effort" in sent) sent + "reasoning" else sent

    private fun tools(chat: JSONArray) = JSONArray().apply {
        for (i in 0 until chat.length()) {
            val f = chat.getJSONObject(i).getJSONObject("function")
            put(JSONObject().put("type", "function").put("name", f.getString("name")).put("description", f.optString("description"))
                .put("parameters", f.getJSONObject("parameters")))
        }
    }

    private fun input(messages: JSONArray) = JSONArray().apply {
        for (i in 0 until messages.length()) {
            val m = messages.getJSONObject(i)
            // Items from a Responses reply (reasoning, function calls) go back as they came.
            if (!m.has("role")) { put(m); continue }
            when (val role = m.getString("role")) {
                "tool" -> put(JSONObject().put("type", "function_call_output").put("call_id", m.getString("tool_call_id")).put("output", m.getString("content")))
                "assistant" -> {
                    val text = text(m.opt("content"))
                    if (text.isNotEmpty()) put(JSONObject().put("role", "assistant").put("content", text))
                    m.optJSONArray("tool_calls")?.let { calls ->
                        for (n in 0 until calls.length()) {
                            val c = calls.getJSONObject(n); val f = c.getJSONObject("function")
                            put(JSONObject().put("type", "function_call").put("call_id", c.getString("id")).put("name", f.getString("name")).put("arguments", f.getString("arguments")))
                        }
                    }
                }
                else -> put(JSONObject().put("role", role).put("content", parts(m.opt("content"))))
            }
        }
    }

    private fun text(content: Any?): String = when (content) {
        is String -> content
        is JSONArray -> (0 until content.length()).mapNotNull { content.optJSONObject(it)?.takeIf { p -> p.optString("type") == "text" }?.optString("text") }.joinToString("\n")
        else -> ""
    }

    private fun parts(content: Any?): Any = when (content) {
        is JSONArray -> JSONArray().apply {
            for (i in 0 until content.length()) {
                val p = content.getJSONObject(i)
                when (p.optString("type")) {
                    "text" -> put(JSONObject().put("type", "input_text").put("text", p.getString("text")))
                    "image_url" -> put(JSONObject().put("type", "input_image").put("image_url", p.getJSONObject("image_url").getString("url")))
                }
            }
        }
        else -> content as? String ?: ""
    }

    class Assembler(private val limit: Int) {
        private val items = mutableListOf<JSONObject>()
        private val calls = mutableListOf<AiToolCall>()
        private var size = 0
        private var usage: AiUsage? = null
        private var truncated = false
        var finished = false; private set

        fun accept(event: JSONObject, fail: (String) -> Nothing): String {
            when (event.optString("type")) {
                "response.output_text.delta" -> return (event.opt("delta") as? String).orEmpty().also { grow(it.length) }
                "response.output_item.done" -> event.optJSONObject("item")?.let(::keep)
                "response.completed", "response.incomplete" -> {
                    finished = true
                    val response = event.optJSONObject("response")
                    usage = AiUsage.fromResponses(response?.optJSONObject("usage"))
                    truncated = response?.optJSONObject("incomplete_details")?.opt("reason") == "max_output_tokens"
                }
                "response.failed" -> fail(JSONObject().put("error", event.optJSONObject("response")?.optJSONObject("error") ?: JSONObject()).toString())
                "error" -> fail(JSONObject().put("error", event).toString())
            }
            return ""
        }

        private fun keep(item: JSONObject) {
            when (item.optString("type")) {
                "reasoning" -> { grow(item.toString().length); items += item }
                "message" -> item.optJSONArray("content")?.let { parts ->
                    val text = (0 until parts.length()).mapNotNull { parts.optJSONObject(it)?.takeIf { p -> p.optString("type") == "output_text" }?.optString("text") }.joinToString("")
                    if (text.isNotEmpty()) items += JSONObject().put("role", "assistant").put("content", text)
                }
                "function_call" -> {
                    val arguments = item.optString("arguments")
                    grow(arguments.length)
                    check(calls.size < 64) { AiText.t(AiMsg.WEB_TOOL_ARGS_INVALID) }
                    val call = AiToolCall(item.optString("call_id").ifEmpty { "call_${calls.size}" }, item.optString("name"), arguments)
                    calls += call
                    items += JSONObject().put("type", "function_call").put("call_id", call.id).put("name", call.name).put("arguments", arguments)
                }
            }
        }

        fun grow(by: Int) { size += by; check(size <= limit) { AiText.t(AiMsg.ANSWER_TOO_LONG) } }

        fun reply(content: String) = AiReply(content, calls = calls.filter { it.name.isNotEmpty() },
            items = if (calls.isEmpty()) emptyList() else items.toList(), usage = usage, truncated = truncated)
    }
}
