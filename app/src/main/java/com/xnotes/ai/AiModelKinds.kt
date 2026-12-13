package com.xnotes.ai

object AiModelKinds {
    enum class Kind { CHAT, IMAGE, OTHER }

    private val IMAGE = listOf("gpt-image", "dall-e", "image", "imagen", "flux", "stable-diffusion", "sdxl", "sd3", "kolors", "cogview", "midjourney", "seedream")
    private val OTHER = listOf("embedding", "whisper", "tts", "transcribe", "moderation", "rerank", "audio", "realtime", "speech", "babbage", "davinci")

    fun kind(model: String): Kind {
        val name = model.trim().lowercase()
        return when {
            IMAGE.any { it in name } -> Kind.IMAGE
            OTHER.any { it in name } -> Kind.OTHER
            else -> Kind.CHAT
        }
    }
}
