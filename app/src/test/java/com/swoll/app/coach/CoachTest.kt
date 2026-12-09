package com.swoll.app.coach

import android.content.ContextWrapper
import com.swoll.app.AppContainer
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoachToolsTest {
    private val tools = CoachTools(AppActions(AppContainer(ContextWrapper(null))))

    @Suppress("UNCHECKED_CAST")
    private fun checkStrict(path: String, schema: Map<String, Any>) {
        if (schema["type"] == "object") {
            assertEquals("$path additionalProperties", false, schema["additionalProperties"])
            val props = schema["properties"] as Map<String, Map<String, Any>>
            assertTrue("$path required ⊆ properties", props.keys.containsAll(schema["required"] as List<String>))
            props.forEach { (k, v) -> checkStrict("$path.$k", v) }
        }
        (schema["items"] as? Map<String, Any>)?.let { checkStrict("$path[]", it) }
    }

    @Test fun everyToolSchemaIsStrict() {
        tools.all.forEach { checkStrict(it.name, it.schema) }
    }

    @Suppress("UNCHECKED_CAST")
    private fun optionalCount(schema: Map<String, Any>): Int {
        var n = 0
        if (schema["type"] == "object") {
            val props = schema["properties"] as Map<String, Map<String, Any>>
            n += props.keys.count { it !in (schema["required"] as List<String>) }
            n += props.values.sumOf { optionalCount(it) }
        }
        (schema["items"] as? Map<String, Any>)?.let { n += optionalCount(it) }
        return n
    }

    /** API limits for strict tools in one request (structured outputs docs: 20 tools, 24 optional params). */
    @Test fun strictToolsStayWithinApiLimits() {
        val strict = tools.all.filter { it.strict }
        assertTrue("${strict.size} strict tools", strict.size <= 20)
        val optional = strict.sumOf { optionalCount(it.schema) }
        assertTrue("$optional optional params across strict tools", optional <= 24)
    }

    @Test fun toolNamesAreUniqueAndValid() {
        assertEquals(tools.all.size, tools.byName.size)
        tools.all.forEach { assertTrue(it.name, Regex("^[a-z_]{1,64}$").matches(it.name)) }
    }

    @Test fun destructiveToolsNeedConfirmation() {
        assertEquals(
            setOf("save_program", "finish_workout", "abandon_workout", "delete_workout", "remove_workout_exercise"),
            tools.all.filter { it.needsConfirmation }.map { it.name }.toSet(),
        )
    }

    @Test fun clientLineGivesStatsInUserUnits() {
        assertEquals(
            "client: age 34; sex FEMALE; body weight 132.3 lb; height 65 in",
            clientLine(34, com.swoll.app.domain.Sex.FEMALE, 60.0, 165.1, com.swoll.app.domain.Units.LB),
        )
        assertEquals(
            "client: age 34; sex MALE; body weight 80 kg; height 180 cm",
            clientLine(34, com.swoll.app.domain.Sex.MALE, 80.0, 180.0, com.swoll.app.domain.Units.KG),
        )
    }

    @Test fun clientLineSaysWhatIsUnknown() {
        assertEquals(
            "client: age unknown; sex unknown; body weight unknown; height unknown",
            clientLine(null, null, null, null, com.swoll.app.domain.Units.LB),
        )
    }

    @Test fun bodyLineShowsWhatIsKnownAndIsOmittedOtherwise() {
        assertEquals("body: body fat 29.5%; BMI 28.8", bodyLine(29.5, 28.84))
        assertEquals("body: BMI 22.0", bodyLine(null, 22.0))
        assertEquals(null, bodyLine(null, null))
    }

    @Test fun parsesProgramSpec() {
        val input = Json.parseToJsonElement(
            """{"name":"P","weeks":6,"days":[{"name":"A","slots":[{"exercise_id":"goblet_squat","sets":3,"rep_low":8,"rep_high":12}]}]}""",
        ).jsonObject
        val spec = input.programSpec()
        assertEquals(6, spec.weeks)
        assertEquals("goblet_squat", spec.days.single().slots.single().exerciseId)
    }

    @Test fun parsesOneOffExercises() {
        val input = Json.parseToJsonElement(
            """{"name":"Extra: Arms","exercises":[{"exercise_id":"dumbbell_curl","sets":3,"rep_low":10,"rep_high":15},{"exercise_id":"hammer_curl","sets":2,"rep_low":8,"rep_high":12}]}""",
        ).jsonObject
        val exercises = input.oneOffExercises()
        assertEquals(listOf("dumbbell_curl", "hammer_curl"), exercises.map { it.exerciseId })
        assertEquals(10, exercises[0].repLow)
        assertEquals(2, exercises[1].sets)
    }

    @Test fun rejectsInvalidProgram() {
        val a = AppActions(AppContainer(ContextWrapper(null)))
        val bad = Json.parseToJsonElement(
            """{"name":"P","weeks":6,"days":[{"name":"A","slots":[{"exercise_id":"x","sets":0,"rep_low":8,"rep_high":12}]}]}""",
        ).jsonObject.programSpec()
        assertTrue(runCatching { a.validateProgram(bad) }.isFailure)
    }
}

/** Scripted model: each reply is either text or tool calls. Messages are plain JSON in wire shape. */
private class FakeGateway(private val script: ArrayDeque<ModelReply>) : ModelGateway {
    val sent = mutableListOf<List<HistoryItem>>()
    override suspend fun send(history: List<HistoryItem>): ModelReply { sent += history.toList(); return script.removeFirst() }
    override fun userText(text: String) = HistoryItem("user", """{"role":"user","content":${JsonPrimitive(text)}}""")
    override fun toolResults(results: List<ToolResult>) = HistoryItem(
        "tool_results",
        buildJsonObject {
            put("role", "user")
            put("content", kotlinx.serialization.json.JsonArray(results.map { r ->
                buildJsonObject { put("type", "tool_result"); put("tool_use_id", r.id); put("content", r.content); put("is_error", r.isError) }
            }))
        }.toString(),
    )
}

private fun text(t: String) = ModelReply(Stop.END, t, emptyList(), HistoryItem("assistant", """{"role":"assistant","content":[{"type":"text","text":"$t"}]}"""))
private fun calls(vararg c: ToolCall) = ModelReply(
    Stop.TOOL_USE, "", c.toList(),
    HistoryItem("assistant", buildJsonObject {
        put("role", "assistant")
        put("content", kotlinx.serialization.json.JsonArray(c.map { buildJsonObject { put("type", "tool_use"); put("id", it.id); put("name", it.name); put("input", it.input) } }))
    }.toString()),
)

private class MemoryStore : ChatStore {
    val rows = mutableListOf<Pair<HistoryItem, String>>()
    override suspend fun load() = rows.toList()
    override suspend fun append(item: HistoryItem, displayText: String) { rows += item to displayText }
    override suspend fun clear() = rows.clear()
}

private class FakeTools : ToolRegistry {
    val ran = mutableListOf<String>()
    override val byName = listOf(
        CoachTool("read", "", Schema.obj(emptyMap())) { ran += "read"; JsonPrimitive("data") },
        CoachTool("danger", "", Schema.obj(emptyMap()), needsConfirmation = true) { ran += "danger"; JsonPrimitive("done") },
    ).associateBy { it.name }
    override suspend fun describe(tool: CoachTool, input: JsonObject) = "Do the dangerous thing"
}

class CoachAgentTest {
    private fun results(item: HistoryItem) =
        Json.parseToJsonElement(item.json).jsonObject.getValue("content").jsonArray.map { it.jsonObject }

    @Test fun runsToolAndReturnsResultInOneMessage() = runTest {
        val tools = FakeTools()
        val gw = FakeGateway(ArrayDeque(listOf(calls(ToolCall("t1", "read", JsonObject(emptyMap())), ToolCall("t2", "read", JsonObject(emptyMap()))), text("ok"))))
        val agent = CoachAgent(gw, tools, MemoryStore())
        val r = agent.send("hi")
        assertEquals(TurnResult.Reply("ok"), r)
        val second = gw.sent[1]
        val toolMsg = second.last()
        assertEquals(listOf("t1", "t2"), results(toolMsg).map { (it["tool_use_id"] as JsonPrimitive).content })
        assertEquals(listOf("read", "read"), tools.ran)
    }

    @Test fun destructiveToolWaitsForConfirmation() = runTest {
        val tools = FakeTools()
        val gw = FakeGateway(ArrayDeque(listOf(calls(ToolCall("t1", "read", JsonObject(emptyMap())), ToolCall("t2", "danger", JsonObject(emptyMap()))), text("saved"))))
        val agent = CoachAgent(gw, tools, MemoryStore())
        val r = agent.send("do it")
        assertTrue(r is TurnResult.Confirm)
        assertEquals(listOf("read"), tools.ran)
        assertEquals(1, gw.sent.size)
        assertEquals(TurnResult.Reply("saved"), agent.confirm(true))
        assertEquals(listOf("read", "danger"), tools.ran)
        assertEquals(2, results(gw.sent[1].last()).size)
    }

    @Test fun declinedToolReportsErrorToModel() = runTest {
        val tools = FakeTools()
        val gw = FakeGateway(ArrayDeque(listOf(calls(ToolCall("t1", "danger", JsonObject(emptyMap()))), text("ok, not doing it"))))
        val agent = CoachAgent(gw, tools, MemoryStore())
        agent.send("do it")
        agent.confirm(false)
        assertTrue(tools.ran.isEmpty())
        val res = results(gw.sent[1].last()).single()
        assertEquals(true, (res["is_error"] as JsonPrimitive).content.toBoolean())
    }

    @Test fun stopsOnRefusal() = runTest {
        val gw = FakeGateway(ArrayDeque(listOf(ModelReply(Stop.REFUSAL, "", emptyList(), HistoryItem("assistant", "{}")))))
        val store = MemoryStore()
        val r = CoachAgent(gw, FakeTools(), store).send("x")
        assertTrue(r is TurnResult.Failed)
        assertFalse(store.rows.any { it.first.role.startsWith("assistant") })
    }

    @Test fun interruptedToolCallsGetResultsOnReload() = runTest {
        val store = MemoryStore()
        val gw = FakeGateway(ArrayDeque(listOf(calls(ToolCall("t9", "danger", JsonObject(emptyMap()))))))
        CoachAgent(gw, FakeTools(), store).send("do it")
        // App restarts with the confirmation never answered.
        val gw2 = FakeGateway(ArrayDeque(listOf(text("hello again"))))
        CoachAgent(gw2, FakeTools(), store).send("hi")
        val history = gw2.sent.single()
        val roles = history.map { it.role }
        assertEquals(listOf("user", "assistant_tools", "tool_results", "user"), roles)
        assertEquals("t9", (results(history[2]).single()["tool_use_id"] as JsonPrimitive).content)
    }
}
