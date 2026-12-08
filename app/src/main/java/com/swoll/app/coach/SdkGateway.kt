package com.swoll.app.coach

import com.anthropic.core.JsonValue
import com.anthropic.core.jsonMapper
import com.anthropic.models.beta.messages.BetaCacheControlEphemeral
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaMessageParam
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.BetaTextBlockParam
import com.anthropic.models.beta.messages.BetaTool
import com.anthropic.models.beta.messages.BetaToolResultBlockParam
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/** Talks to the Messages API through the official SDK; history travels as wire-format JSON. */
class SdkGateway(
    private val client: CoachClient,
    private val tools: CoachTools,
    private val system: () -> String,
    private val effort: BetaOutputConfig.Effort = BetaOutputConfig.Effort.MEDIUM,
) : ModelGateway {
    private val mapper = jsonMapper()

    private val betaTools: List<BetaTool> by lazy {
        tools.all.map { t ->
            @Suppress("UNCHECKED_CAST")
            val schema = t.schema
            BetaTool.builder()
                .name(t.name)
                .description(t.description)
                .strict(t.strict)
                .inputSchema(
                    BetaTool.InputSchema.builder()
                        .properties(JsonValue.from(schema["properties"]))
                        .putAdditionalProperty("required", JsonValue.from(schema["required"]))
                        .putAdditionalProperty("additionalProperties", JsonValue.from(false))
                        .build(),
                )
                .build()
        }
    }

    override suspend fun send(history: List<HistoryItem>): ModelReply {
        val params: MessageCreateParams = client.baseParams(effort)
            // Stable system prompt and tools first so they cache; the conversation is cached by the top-level marker.
            .systemOfBetaTextBlockParams(
                listOf(BetaTextBlockParam.builder().text(system()).cacheControl(BetaCacheControlEphemeral.builder().build()).build()),
            )
            .apply { betaTools.forEach { addTool(it) } }
            .messages(history.map { mapper.readValue(it.json, BetaMessageParam::class.java) })
            .cacheControl(BetaCacheControlEphemeral.builder().build())
            .build()
        val msg = client.create(params)
        val stop = when (msg.stopReason().orElse(null)) {
            BetaStopReason.END_TURN -> Stop.END
            BetaStopReason.TOOL_USE -> Stop.TOOL_USE
            BetaStopReason.MAX_TOKENS -> Stop.MAX_TOKENS
            BetaStopReason.REFUSAL -> Stop.REFUSAL
            else -> Stop.OTHER
        }
        val text = msg.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("\n").trim()
        val calls = msg.content().mapNotNull { it.toolUse().orElse(null) }.map {
            ToolCall(it.id(), it.name(), Json.parseToJsonElement(mapper.writeValueAsString(it._input())).jsonObject)
        }
        return ModelReply(stop, text, calls, HistoryItem("assistant", mapper.writeValueAsString(msg.toParam())))
    }

    override fun userText(text: String) =
        HistoryItem(CoachAgent.ROLE_USER, mapper.writeValueAsString(BetaMessageParam.ofUser(text)))

    override fun toolResults(results: List<ToolResult>) = HistoryItem(
        "tool_results",
        mapper.writeValueAsString(
            BetaMessageParam.ofUserOfContentBlockParams(results.map {
                BetaContentBlockParam.ofToolResult(BetaToolResultBlockParam.builder().toolUseId(it.id).content(it.content).isError(it.isError).build())
            }),
        ),
    )
}
