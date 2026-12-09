package com.swoll.app.coach

import com.swoll.app.AppContainer
import com.swoll.app.domain.Loading
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Owns the two conversations and the live app context sent with each user message. */
/** Age, sex, weight and height on every turn, so no program or workout change is made without them. */
internal fun clientLine(age: Int?, sex: com.swoll.app.domain.Sex?, weightKg: Double?, heightCm: Double?, units: com.swoll.app.domain.Units): String {
    val lb = units == com.swoll.app.domain.Units.LB
    fun r(v: Double) = (Math.round(v * 10) / 10.0).let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() }
    val weight = weightKg?.let { "${r(com.swoll.app.domain.kgToUnit(it, units))} ${if (lb) "lb" else "kg"}" } ?: "unknown"
    val height = heightCm?.let { if (lb) "${r(it / 2.54)} in" else "${r(it)} cm" } ?: "unknown"
    return "client: age ${age ?: "unknown"}; sex ${sex?.name ?: "unknown"}; body weight $weight; height $height"
}

/** Body fat and BMI for context; null when neither is known. Not required like the client line, so never "unknown". */
internal fun bodyLine(bodyFatPct: Double?, bmi: Double?): String? {
    val parts = listOfNotNull(bodyFatPct?.let { "body fat ${"%.1f".format(it)}%" }, bmi?.let { "BMI ${"%.1f".format(it)}" })
    return if (parts.isEmpty()) null else "body: " + parts.joinToString("; ")
}

class CoachRepository(private val c: AppContainer) {
    val actions = AppActions(c)
    val tools = CoachTools(actions)
    private val mutex = Mutex()

    private var libraryText: Pair<String, String>? = null

    private suspend fun prompts(): Pair<String, String> = libraryText ?: c.ready().let { c.workouts.library().values }.let {
        (CoachPrompts.coach(it) to CoachPrompts.onboarding(it)).also { p -> libraryText = p }
    }

    private val agents = mutableMapOf<String, CoachAgent>()

    private suspend fun agent(conversation: String): CoachAgent = agents[conversation] ?: run {
        val (coach, onboarding) = prompts()
        val system = if (conversation == ONBOARDING) onboarding else coach
        CoachAgent(SdkGateway(c.coachClient, tools, { system }), tools, RoomChatStore(c.db.chat(), conversation))
            .also { agents[conversation] = it }
    }

    suspend fun send(conversation: String, text: String, screen: String): TurnResult = mutex.withLock {
        agent(conversation).send(text, context(screen))
    }

    suspend fun confirm(conversation: String, approved: Boolean): TurnResult = mutex.withLock {
        agent(conversation).confirm(approved)
    }

    /**
     * Sends one message with the full system prompt and every tool, so schema problems (the API's
     * strict-tool limits, an invalid schema) surface in Settings instead of mid-workout. Not saved to chat.
     */
    suspend fun testConnection(): Result<String> = runCatching {
        val system = prompts().first
        val gateway = SdkGateway(c.coachClient, tools, { system }, com.anthropic.models.beta.messages.BetaOutputConfig.Effort.LOW)
        val reply = gateway.send(listOf(gateway.userText("Connection test. Reply with exactly: Coach is ready. Don't call any tools.")))
        check(reply.stop != Stop.REFUSAL) { "The request was declined." }
        reply.text.ifBlank { "(empty reply)" }
    }

    suspend fun reset(conversation: String) = mutex.withLock { agent(conversation).reset() }

    suspend fun context(screen: String): String = buildString {
        val p = c.profile.get()
        appendLine("screen: $screen")
        appendLine("local_time: ${ZonedDateTime.now().format(DateTimeFormatter.ofPattern("EEE yyyy-MM-dd HH:mm"))}")
        appendLine("location: ${p.currentLocation.name}; units: ${p.units.name.lowercase()}; onboarded: ${p.onboarded}")
        val weightKg = c.health.currentWeightKg(p.bodyWeightKg)
        appendLine(clientLine(p.age, p.sex, weightKg, p.heightCm, p.units))
        bodyLine(c.health.latestBodyFatPct(), com.swoll.app.domain.Bmi.of(weightKg, p.heightCm))?.let { appendLine(it) }
        appendLine("health_notes: ${p.injuries.ifBlank { "none recorded" }}")
        com.swoll.app.domain.StartingLoad.cautions(p.injuries).forEach { appendLine("caution: $it") }
        val r = c.health.today()
        if (!r.isEmpty) {
            appendLine("recovery: " + listOfNotNull(
                r.sleepMinutes?.let { "sleep ${it / 60}h${it % 60}m" }, r.restingHeartRate?.let { "resting HR ${it.toInt()}" },
                r.hrvRmssdMs?.let { "HRV ${it.toInt()}ms" }, r.avgHeartRate?.let { "avg HR ${it.toInt()}" }, r.steps?.let { "steps $it" },
            ).joinToString(", "))
        }
        c.workouts.live()?.let { live ->
            val cur = live.current
            appendLine("workout_in_progress: ${live.session.name} (session_id ${live.session.id}), readiness ${live.session.readiness.name}, " +
                "${(System.currentTimeMillis() - live.session.startedAt) / 60_000} min elapsed")
            if (cur != null) {
                val weight = cur.entry.targetWeightKg?.takeIf { Loading.isLoaded(cur.exercise.loadType) && it > 0 }?.let { " @ ${Loading.display(it, p.units)}" } ?: ""
                appendLine("current_exercise: ${cur.exercise.name} (session_exercise_id ${cur.entry.id}, exercise_id ${cur.exercise.id}), " +
                    "set ${cur.workingDone + 1} of ${cur.entry.targetSets}, ${cur.entry.repLow}-${cur.entry.repHigh} reps$weight")
            }
        }
    }.trim()

    companion object {
        const val COACH = "coach"
        const val ONBOARDING = "onboarding"
    }
}
