package com.xnotes.ai

import org.json.JSONObject

class AiImage(val bytes: ByteArray, val extension: String)

object AiImages {
    const val MAX_PROMPT = 4000
    const val MAX_BYTES = 15 * 1024 * 1024
    const val MAX_RESPONSE = 24 * 1024 * 1024

    fun endpoint(url: String): String = AiProtocol.base(url) + "/images/generations"

    fun size(model: String): String = when {
        model.startsWith("dall-e-2") -> "1024x1024"
        model.startsWith("dall-e") -> "1024x1792"
        else -> "1024x1536"
    }

    fun request(model: String, prompt: String): JSONObject {
        val text = prompt.trim()
        require(model.isNotBlank()) { AiText.t(AiMsg.IMAGE_MODEL_REQUIRED) }
        require(text.isNotEmpty()) { AiText.t(AiMsg.IMAGE_INVALID_REPLY) }
        return JSONObject().put("model", model).put("prompt", text.take(MAX_PROMPT)).put("n", 1).put("size", size(model))
            // DALL·E answers with a link unless asked for the data; gpt-image always sends data and refuses the field.
            .also { if (model.startsWith("dall-e")) it.put("response_format", "b64_json") }
    }

    fun decode(body: String): AiImage {
        val data = runCatching { JSONObject(body).getJSONArray("data").getJSONObject(0) }.getOrNull()
        val encoded = data?.opt("b64_json") as? String ?: throw IllegalStateException(AiText.t(AiMsg.IMAGE_INVALID_REPLY))
        val bytes = runCatching { java.util.Base64.getMimeDecoder().decode(encoded) }.getOrNull() ?: throw IllegalStateException(AiText.t(AiMsg.IMAGE_INVALID_REPLY))
        check(bytes.size <= MAX_BYTES) { AiText.t(AiMsg.IMAGE_TOO_LARGE) }
        val ext = extension(bytes) ?: throw IllegalStateException(AiText.t(AiMsg.IMAGE_INVALID_REPLY))
        return AiImage(bytes, ext)
    }

    fun extension(b: ByteArray): String? = when {
        b.size >= 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte() -> "png"
        b.size >= 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte() -> "jpg"
        b.size >= 12 && String(b, 0, 4, Charsets.US_ASCII) == "RIFF" && String(b, 8, 4, Charsets.US_ASCII) == "WEBP" -> "webp"
        else -> null
    }
}
