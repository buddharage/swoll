package com.swoll.app.coach

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** One API message in wire format. History is append-only so replayed thinking blocks stay valid. */
data class HistoryItem(val role: String, val json: String)

data class ToolCall(val id: String, val name: String, val input: JsonObject)
data class ToolResult(val id: String, val content: String, val isError: Boolean)

enum class Stop { END, TOOL_USE, MAX_TOKENS, REFUSAL, OTHER }

data class ModelReply(val stop: Stop, val text: String, val toolCalls: List<ToolCall>, val item: HistoryItem)

/** The model call, behind an interface so the loop can be tested without the network. */
interface ModelGateway {
    suspend fun send(history: List<HistoryItem>): ModelReply
    fun userText(text: String): HistoryItem
    fun toolResults(results: List<ToolResult>): HistoryItem
}

interface ChatStore {
    suspend fun load(): List<Pair<HistoryItem, String>>
    suspend fun append(item: HistoryItem, displayText: String)
    suspend fun clear()
}

sealed interface TurnResult {
    data class Reply(val text: String) : TurnResult
    data class Confirm(val toolName: String, val summary: String) : TurnResult
    data class Failed(val message: String) : TurnResult
}

/**
 * Manual tool-use loop. A manual loop rather than the SDK's tool runner because some tools must
 * wait for the user's confirmation, and every tool result of a turn has to go back in one message.
 */
class CoachAgent(
    private val gateway: ModelGateway,
    private val tools: ToolRegistry,
    private val store: ChatStore,
    private val maxSteps: Int = 16,
) {
    private val history = mutableListOf<HistoryItem>()
    private var pending: Pending? = null
    private var loaded = false

    private class Pending(val calls: List<ToolCall>, val results: MutableMap<String, ToolResult>)

    val awaitingConfirmation: Boolean get() = pending != null

    suspend fun load() {
        if (loaded) return
        loaded = true
        history += store.load().map { it.first }
        // An app restart can leave tool calls without results; the API rejects that history.
        val last = history.lastOrNull()
        if (last?.role == ROLE_ASSISTANT_TOOLS) {
            val results = toolCallIds(last).map { ToolResult(it, "Not run: the app was closed before this finished.", true) }
            append(gateway.toolResults(results), "")
        }
    }

    suspend fun reset() {
        store.clear(); history.clear(); pending = null
    }

    suspend fun send(text: String, context: String? = null): TurnResult {
        load()
        pending?.let { p -> declineRemaining(p) }
        val body = if (context.isNullOrBlank()) text else "$text\n\n<app_context>\n$context\n</app_context>"
        append(gateway.userText(body), text)
        return loop()
    }

    suspend fun confirm(approved: Boolean): TurnResult {
        val p = pending ?: return TurnResult.Failed("Nothing is waiting for confirmation.")
        val call = p.calls.first { it.id !in p.results && tools.byName[it.name]?.needsConfirmation == true }
        p.results[call.id] = if (approved) execute(call) else ToolResult(call.id, "The user declined this action. Ask what they'd like instead.", true)
        return continueTurn(p)
    }

    private suspend fun declineRemaining(p: Pending) {
        p.calls.filter { it.id !in p.results }.forEach { p.results[it.id] = ToolResult(it.id, "The user moved on without confirming.", true) }
        pending = null
        append(gateway.toolResults(p.calls.map { p.results.getValue(it.id) }), "")
    }

    private suspend fun continueTurn(p: Pending): TurnResult {
        val waiting = p.calls.firstOrNull { it.id !in p.results }
        if (waiting != null) {
            val tool = tools.byName.getValue(waiting.name)
            pending = p
            return TurnResult.Confirm(tool.name, tools.describe(tool, waiting.input))
        }
        pending = null
        append(gateway.toolResults(p.calls.map { p.results.getValue(it.id) }), "")
        return loop()
    }

    private suspend fun loop(): TurnResult {
        repeat(maxSteps) {
            val reply = try {
                gateway.send(history)
            } catch (e: Exception) {
                return TurnResult.Failed(CoachClient.describe(e))
            }
            if (reply.stop == Stop.REFUSAL) {
                return TurnResult.Failed("Coach can't help with that request. Try rephrasing it.")
            }
            val hasTools = reply.toolCalls.isNotEmpty()
            append(reply.item.copy(role = if (hasTools) ROLE_ASSISTANT_TOOLS else ROLE_ASSISTANT), reply.text)
            if (!hasTools) return TurnResult.Reply(reply.text.ifBlank { "(no reply)" })

            if (reply.stop == Stop.MAX_TOKENS) {
                append(gateway.toolResults(reply.toolCalls.map { ToolResult(it.id, "Not run: the response was cut off.", true) }), "")
                return TurnResult.Reply(reply.text + "\n\n(The reply was cut off; ask again.)")
            }

            val results = mutableMapOf<String, ToolResult>()
            for (call in reply.toolCalls) {
                val tool = tools.byName[call.name]
                if (tool == null) {
                    results[call.id] = ToolResult(call.id, "Unknown tool ${call.name}.", true)
                } else if (!tool.needsConfirmation) {
                    results[call.id] = execute(call)
                }
            }
            val p = Pending(reply.toolCalls, results)
            if (reply.toolCalls.any { it.id !in results }) return continueTurn(p)
            append(gateway.toolResults(reply.toolCalls.map { results.getValue(it.id) }), "")
        }
        return TurnResult.Failed("Coach took too many steps. Try a simpler request.")
    }

    private suspend fun execute(call: ToolCall): ToolResult = try {
        val out: JsonElement = tools.byName.getValue(call.name).run(call.input)
        ToolResult(call.id, if (out is JsonPrimitive && out.isString) out.content else out.toString(), false)
    } catch (e: Exception) {
        ToolResult(call.id, "Error: ${e.message ?: e::class.simpleName}", true)
    }

    private suspend fun append(item: HistoryItem, display: String) {
        history += item
        store.append(item, display)
    }

    companion object {
        const val ROLE_USER = "user"
        const val ROLE_ASSISTANT = "assistant"
        const val ROLE_ASSISTANT_TOOLS = "assistant_tools"

        /** tool_use ids in a wire-format assistant message. */
        fun toolCallIds(item: HistoryItem): List<String> = runCatching {
            Json.parseToJsonElement(item.json).jsonObject["content"]!!.jsonArray
                .map { it.jsonObject }
                .filter { it["type"]?.jsonPrimitive?.content == "tool_use" }
                .map { it.getValue("id").jsonPrimitive.content }
        }.getOrDefault(emptyList())
    }
}
