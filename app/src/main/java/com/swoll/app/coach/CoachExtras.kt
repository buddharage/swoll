package com.swoll.app.coach

import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.swoll.app.AppContainer

/** One-shot Coach requests that upgrade the local warm-up and tip when a key and network are available. */
class CoachExtras(private val c: AppContainer) {

    private suspend fun ask(prompt: String): String? {
        if (!c.apiKeys.hasKey) return null
        return runCatching {
            val reply = c.coachClient.create(
                c.coachClient.baseParams(BetaOutputConfig.Effort.LOW, maxTokens = 4_000).addUserMessage(prompt).build(),
            )
            if (reply.stopReason().orElse(null) == BetaStopReason.REFUSAL) null
            else reply.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("\n").trim().ifBlank { null }
        }.getOrNull()
    }

    suspend fun warmup(): String? {
        val live = c.workouts.live() ?: return null
        val p = c.profile.get()
        return ask(
            "Write a 5-minute dynamic warm-up for a complete beginner about to do: " +
                live.exercises.joinToString { it.exercise.name } +
                ". Location: ${live.session.location.label}. Injuries or limits: ${p.injuries.ifBlank { "none" }}. " +
                "Give 5 or 6 drills as a plain list, each 'Name (seconds): one short cue'. Times must add up to 300 seconds. No intro or outro.",
        )
    }

    suspend fun tip(): String? {
        val r = c.lastFinish ?: return null
        val sets = c.db.sets().forSession(r.session.id)
        val lib = c.workouts.library()
        val log = sets.filter { !it.isWarmup }.groupBy { it.exerciseId }.entries.joinToString("; ") { (id, s) ->
            "${lib[id]?.name}: " + s.joinToString { "${it.weightKg}kg x ${it.reps}" + (it.rpe?.let { r -> " RPE$r" } ?: "") }
        }
        return ask(
            "You're a supportive coach for a complete beginner. From this workout log, give ONE specific, actionable tip " +
                "for their next session in at most two sentences. Log: $log. Rule-based suggestion to improve on: ${r.tip}",
        )
    }
}
