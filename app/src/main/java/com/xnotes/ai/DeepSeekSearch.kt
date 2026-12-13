package com.xnotes.ai

import java.net.URI
import org.json.JSONObject

data class AiWebSource(val url: String, val title: String = "", val snippet: String = "", val summary: String = "", val date: String = "")

object DeepSeekSearch {
    const val ENDPOINT = "https://api.deepseek.com/v1/tools/search"
    const val FETCH_ENDPOINT = "https://api.deepseek.com/v1/tools/fetch"
    const val COUNT = 10
    const val MAX_QUERY = 128

    fun request(query: String, question: String = ""): JSONObject {
        val value = query.trim()
        require(value.isNotEmpty() && value.codePointCount(0, value.length) <= MAX_QUERY) { AiText.t(AiMsg.SEARCH_QUERY_LENGTH) }
        val body = JSONObject().put("query", value).put("count", COUNT).put("need_content", false)
        bounded(question)?.let { body.put("ori_question", it) }
        return body
    }

    private fun bounded(question: String): String? {
        val folded = question.replace(Regex("\\s+"), " ").trim()
        if (folded.isEmpty()) return null
        val end = if (folded.codePointCount(0, folded.length) <= MAX_QUERY) folded.length else folded.offsetByCodePoints(0, MAX_QUERY)
        return folded.substring(0, end)
    }

    fun sources(response: String): List<AiWebSource> {
        val json = JSONObject(response)
        check(!json.has("error")) { AiText.t(AiMsg.SEARCH_RETURNED_ERROR) }
        val results = json.getJSONArray("results")
        return (0 until results.length()).mapNotNull { index ->
            val item = results.getJSONObject(index)
            val raw = item.getString("url")
            if (!usableUrl(raw)) null
            else AiWebSource(raw, item.optString("title").take(300), (item.opt("snippet") as? String).orEmpty().take(1000),
                (item.opt("summary") as? String).orEmpty().take(4000), (item.opt("date") as? String).orEmpty().take(40))
        }
    }

    fun fetchRequest(url: String): JSONObject {
        require(usableUrl(url)) { AiText.t(AiMsg.FETCH_URL_INVALID) }
        return JSONObject().put("url", url)
    }

    fun content(response: String): String {
        val json = JSONObject(response)
        check(!json.has("error")) { AiText.t(AiMsg.FETCH_RETURNED_ERROR) }
        return json.opt("content") as? String ?: throw IllegalStateException(AiText.t(AiMsg.FETCH_RETURNED_ERROR))
    }

    fun usableUrl(raw: String): Boolean {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return false
        return uri.scheme in listOf("https", "http") && !uri.host.isNullOrBlank() && uri.userInfo == null && raw.length <= 8192
    }
}
