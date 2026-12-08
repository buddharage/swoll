package com.swoll.app.coach

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaMessage
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.BetaThinkingConfigAdaptive
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Coach model: strong multi-step tool use at half Opus pricing. */
const val COACH_MODEL = "claude-sonnet-5-5"

/** Builds an Anthropic client from the user's stored key. The SDK is blocking, so every call hops to IO. */
class CoachClient(private val apiKey: () -> String?) {

    @Volatile private var cached: Pair<String, AnthropicClient>? = null

    fun client(): AnthropicClient {
        val key = apiKey() ?: throw MissingApiKeyException()
        cached?.let { (k, c) -> if (k == key) return c }
        return AnthropicOkHttpClient.builder().apiKey(key).build().also { cached = key to it }
    }

    /** Base request every Coach call shares: model, adaptive thinking, effort and the refusal fallback. */
    fun baseParams(effort: BetaOutputConfig.Effort = BetaOutputConfig.Effort.MEDIUM, maxTokens: Long = 16_000): MessageCreateParams.Builder =
        MessageCreateParams.builder()
            .model(COACH_MODEL)
            .maxTokens(maxTokens)
            .thinking(BetaThinkingConfigAdaptive.builder().build())
            .outputConfig(BetaOutputConfig.builder().effort(effort).build())
            .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
            .fallbacksDefault()

    suspend fun create(params: MessageCreateParams): BetaMessage = withContext(Dispatchers.IO) {
        client().beta().messages().create(params)
    }

    companion object {
        fun describe(t: Throwable): String = when (t) {
            is MissingApiKeyException -> "Add your Anthropic API key in Settings first."
            is UnauthorizedException -> "That API key was rejected. Check it in the Claude Console."
            is PermissionDeniedException -> "This key isn't allowed to use $COACH_MODEL."
            is RateLimitException -> "Rate limited by the API. Try again in a minute."
            is AnthropicIoException -> "Couldn't reach the API. Check your connection."
            is AnthropicServiceException -> "API error ${t.statusCode()}: ${t.message}"
            else -> t.message ?: t.toString()
        }
    }
}

class MissingApiKeyException : IllegalStateException("No Anthropic API key")
