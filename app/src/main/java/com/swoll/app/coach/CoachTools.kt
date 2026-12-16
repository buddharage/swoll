package com.swoll.app.coach

import com.swoll.app.data.db.DaySpec
import com.swoll.app.data.db.ProgramSpec
import com.swoll.app.data.db.SlotSpec
import com.swoll.app.domain.Equipment
import com.swoll.app.domain.Location
import com.swoll.app.domain.MovementPattern
import com.swoll.app.domain.Units
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class CoachTool(
    val name: String,
    val description: String,
    val schema: Map<String, Any>,
    /** Shown to the user as a confirm card before it runs. */
    val needsConfirmation: Boolean = false,
    /**
     * Grammar-constrained inputs. The API caps a request at 20 strict tools and 24 optional parameters
     * across them, so only tools that change data are strict; the rest are validated when they run.
     */
    val strict: Boolean = false,
    val run: suspend (JsonObject) -> JsonElement,
)

/** JSON Schema builders for strict tools: every object closes with additionalProperties=false. */
object Schema {
    fun obj(props: Map<String, Map<String, Any>>, required: List<String> = emptyList()): Map<String, Any> {
        require(props.keys.containsAll(required)) { "required lists unknown properties" }
        return mapOf("type" to "object", "properties" to props, "required" to required, "additionalProperties" to false)
    }
    fun str(d: String) = mapOf("type" to "string", "description" to d)
    fun enumOf(d: String, values: List<String>) = mapOf("type" to "string", "description" to d, "enum" to values)
    fun int(d: String) = mapOf("type" to "integer", "description" to d)
    fun num(d: String) = mapOf("type" to "number", "description" to d)
    fun bool(d: String) = mapOf("type" to "boolean", "description" to d)
    fun arr(d: String, items: Map<String, Any>) = mapOf("type" to "array", "description" to d, "items" to items)
}

interface ToolRegistry {
    val byName: Map<String, CoachTool>
    suspend fun describe(tool: CoachTool, input: JsonObject): String
}

/** Tool definitions and dispatch. Names and argument shapes match the MCP server where they overlap. */
class CoachTools(private val a: AppActions) : ToolRegistry {

    private val locations = Location.entries.map { it.name }
    private val patterns = MovementPattern.entries.map { it.name }
    private val equipment = Equipment.entries.map { it.name }
    private val screens = listOf("today", "workout", "progress", "settings")
    private val drill = Schema.obj(mapOf(
        "name" to Schema.str("Drill name, e.g. 'Easy cycling'."),
        "seconds" to Schema.int("10 to 600."),
        "cue" to Schema.str("One short cue."),
    ), listOf("name", "seconds", "cue"))

    private val warmupSet = Schema.obj(mapOf(
        "weight" to Schema.num("Weight in the user's units; 0 for bodyweight."),
        "reps" to Schema.int("Reps, 1 to 50."),
    ), listOf("weight", "reps"))
    private val warmupSetsDescription = "Warm-up sets before the working sets, lightest first, up to 6. The app plans none on its own; [] removes them."

    val all: List<CoachTool> = listOf(
        CoachTool("get_profile", "Read the user's profile: goals, schedule, injuries, units, body weight, the equipment available at each location and each location's warm-up. Call this before giving personalised advice if you haven't this conversation.",
            Schema.obj(emptyMap())) { a.profile() },
        CoachTool("get_today_plan", "Read the next program day as it would run at a location, after automatic equipment substitutions and progression. Call when the user asks what's on today or before starting a workout.",
            Schema.obj(mapOf(
                "location" to Schema.enumOf("Location; omit for the current one.", locations),
                "day_id" to Schema.str("A program day from get_program, to run a different day than the next one."),
            ))) { a.todayPlan(it.loc("location"), it.str("day_id")) },
        CoachTool("get_program", "Read the whole active program with day_id and slot_id values. Call before editing the program.",
            Schema.obj(emptyMap())) { a.program() },
        CoachTool("get_exercise_history", "Read recent working sets for one exercise, newest session first. Weights are in the user's units.",
            Schema.obj(mapOf("exercise_id" to Schema.str("Exercise id from the library."), "limit_sessions" to Schema.int("Sessions to return, 1 to 20. Default 5.")), listOf("exercise_id"))) {
            a.exerciseHistory(it.req("exercise_id"), it.int("limit_sessions") ?: 5)
        },
        CoachTool("get_personal_records", "Read the heaviest set and most reps ever logged for every exercise the user has done.",
            Schema.obj(emptyMap())) { a.personalRecords() },
        CoachTool("get_weekly_volume", "Read this week's working sets per muscle with UNDER/OK/OVER flags (target 6 to 20).",
            Schema.obj(emptyMap())) { a.weeklyVolume() },
        CoachTool("get_recovery", "Read today's sleep, resting heart rate, HRV and steps from Health Connect, with 14-day averages. For how recovered each muscle is, use get_muscle_recovery.",
            Schema.obj(emptyMap())) { a.recovery() },
        CoachTool("get_health", "Read everything Health Connect has per day, newest first: activity and calories, distance, heart rate, HRV, SpO2, respiratory rate, blood pressure and glucose, temperature, sleep, weight and body composition, VO2 max, food and water, and workouts logged by other apps. Keys carry their units; a missing key means no data that day.",
            Schema.obj(mapOf("days" to Schema.int("Days to return, 1 to 90. Default 7.")))) { a.health(it.int("days") ?: 7) },
        CoachTool("get_muscle_recovery", "Read each muscle's estimated recovery (0-100%) from the last 48 hours of lifting; muscles not listed are fully recovered. Call before designing a one-off workout so it favours fresh muscles.",
            Schema.obj(emptyMap())) { a.muscleRecovery() },
        CoachTool("search_exercises", "Search the exercise library. Only exercise_id values returned here (or by other tools) are valid anywhere else.",
            Schema.obj(mapOf(
                "query" to Schema.str("Words in the name or a muscle, e.g. 'row' or 'glutes'."),
                "pattern" to Schema.enumOf("Movement pattern filter.", patterns),
                "location" to Schema.enumOf("Only exercises possible with that location's equipment.", locations),
                "joint_friendly_only" to Schema.bool("Only exercises that are easy on the joints."),
            ))) { a.searchExercises(it.str("query"), it.str("pattern")?.let(MovementPattern::valueOf), it.loc("location"), it.bool("joint_friendly_only") ?: false) },
        CoachTool("get_strength_score", "Read the user's strength score (0-100) overall, per muscle and per lift, from their best lifts in the last 90 days against standards for their sex and body weight.",
            Schema.obj(emptyMap())) { a.strengthScore() },
        CoachTool("get_form_cues", "Read the setup, execution, breathing cues and two common beginner mistakes for an exercise. Call when the user asks to check their form.",
            Schema.obj(mapOf("exercise_id" to Schema.str("Exercise id.")), listOf("exercise_id"))) { a.formCues(it.req("exercise_id")) },
        CoachTool("get_live_workout", "Read the workout in progress: session_exercise_id values, targets, logged sets with set_id, and elapsed minutes. Call before any in-workout change.",
            Schema.obj(emptyMap())) { a.liveWorkout() },
        CoachTool("find_alternatives", "List ranked swap options for an exercise in the live workout that use what's available. Use joint_friendly_only when something hurts or feels awkward, and unavailable_equipment when a machine or bench is taken.",
            Schema.obj(mapOf(
                "session_exercise_id" to Schema.str("From get_live_workout."),
                "joint_friendly_only" to Schema.bool("Only joint-friendly options."),
                "unavailable_equipment" to Schema.arr("Equipment that's taken or missing right now.", Schema.enumOf("Equipment", equipment)),
            ), listOf("session_exercise_id"))) {
            a.alternatives(it.req("session_exercise_id"), it.bool("joint_friendly_only") ?: false, it.equipment("unavailable_equipment") ?: emptySet())
        },

        CoachTool("save_profile", "Update the user's profile, equipment and per-location warm-ups. During onboarding call it once you know their goals, schedule and equipment, with mark_onboarded true. Only include fields you're changing.",
            Schema.obj(mapOf(
                "name" to Schema.str("First name."),
                "goals" to Schema.str("Goals in the user's words."),
                "days_per_week" to Schema.int("Training days per week, 1 to 7."),
                "session_minutes" to Schema.int("Typical session length in minutes."),
                "injuries" to Schema.str("Injuries or mobility limits; empty string if none."),
                "units" to Schema.enumOf("Weight units.", listOf("lb", "kg")),
                "body_weight" to Schema.num("Body weight in the units given or the user's current units. Only when Health Connect has no weight (see get_profile body_weight_source)."),
                "birth_date" to Schema.str("Date of birth, YYYY-MM-DD. Ask for it rather than their age."),
                "sex" to Schema.enumOf("Sex, for calorie estimates and programming.", listOf("MALE", "FEMALE")),
                "height" to Schema.num("Height: inches if the units are lb, centimetres if kg."),
                "home_equipment" to Schema.arr("Full list of equipment at home.", Schema.enumOf("Equipment", equipment)),
                "gym_equipment" to Schema.arr("Full list of equipment at the gym.", Schema.enumOf("Equipment", equipment)),
                "mark_onboarded" to Schema.bool("True once onboarding is complete."),
                "experience" to Schema.str("Training experience in the user's words, e.g. 'Complete beginner' or 'lifted in college'."),
                "current_location" to Schema.enumOf("Where they usually train now.", listOf("GYM", "HOME")),
                "gym_warmup" to Schema.arr("Full warm-up shown before every gym workout, replacing the current one (see get_profile warmups).", drill),
                "home_warmup" to Schema.arr("Full warm-up shown before every home or bodyweight workout, replacing the current one.", drill),
                "clear" to Schema.arr("Fields to erase when the user asks to remove them; gym_warmup or home_warmup restores the built-in warm-up.", Schema.enumOf("Field", listOf("birth_date", "sex", "height", "body_weight", "gym_warmup", "home_warmup"))),
            ))) {
            a.saveProfile(ProfileUpdate(
                name = it.str("name"), goals = it.str("goals"), daysPerWeek = it.int("days_per_week"),
                sessionMinutes = it.int("session_minutes"), injuries = it.str("injuries"),
                units = it.str("units")?.let { u -> if (u == "kg") Units.KG else Units.LB },
                bodyWeight = it.num("body_weight"), birthDate = it.str("birth_date"),
                sex = it.str("sex")?.let(com.swoll.app.domain.Sex::valueOf), height = it.num("height"),
                homeEquipment = it.equipment("home_equipment"),
                gymEquipment = it.equipment("gym_equipment"), markOnboarded = it.bool("mark_onboarded"),
                experience = it.str("experience"), currentLocation = it.loc("current_location"),
                gymWarmup = it.drills("gym_warmup"), homeWarmup = it.drills("home_warmup"),
                clear = (it["clear"] as? JsonArray)?.map { c -> c.jsonPrimitive.content }?.toSet(),
            ))
        },
        CoachTool("save_program", "Replace the active training program. The user confirms before it is saved. Every exercise_id must come from search_exercises. Use gym-equipment exercises; the app swaps them automatically at home.",
            Schema.obj(mapOf(
                "name" to Schema.str("Program name, e.g. 'Beginner Full Body (3 days)'."),
                "description" to Schema.str("One or two sentences on how to run it."),
                "weeks" to Schema.int("Length in weeks, 1 to 52."),
                "days" to Schema.arr("Training days in rotation order.", Schema.obj(mapOf(
                    "name" to Schema.str("e.g. 'Day A'."),
                    "focus" to Schema.str("Short description."),
                    "slots" to Schema.arr("Exercises in order.", Schema.obj(mapOf(
                        "exercise_id" to Schema.str("Library id."),
                        "sets" to Schema.int("Working sets, 1 to 8."),
                        "rep_low" to Schema.int("Bottom of the rep range (seconds for holds and carries)."),
                        "rep_high" to Schema.int("Top of the rep range."),
                        "notes" to Schema.str("Optional cue for this slot."),
                    ), listOf("exercise_id", "sets", "rep_low", "rep_high"))),
                ), listOf("name", "slots"))),
            ), listOf("name", "weeks", "days")), needsConfirmation = true, strict = true) { a.saveProgram(it.programSpec()) },
        CoachTool("edit_program_slot", "Change one exercise slot in the program (exercise, sets, rep range or cue). Get slot_id from get_program.",
            Schema.obj(mapOf(
                "slot_id" to Schema.str("From get_program."),
                "exercise_id" to Schema.str("New exercise id."),
                "sets" to Schema.int("Working sets."),
                "rep_low" to Schema.int("Bottom of rep range."),
                "rep_high" to Schema.int("Top of rep range."),
                "notes" to Schema.str("Cue shown for this slot; empty string clears it."),
            ), listOf("slot_id")), strict = true) {
            a.editProgramSlot(it.req("slot_id"), it.str("exercise_id"), it.int("sets"), it.int("rep_low"), it.int("rep_high"), it.str("notes"))
        },
        CoachTool("edit_program", "Rename the active program, change its description or its length in weeks. Only include what changes.",
            Schema.obj(mapOf(
                "name" to Schema.str("New name."), "description" to Schema.str("New description."), "weeks" to Schema.int("Length in weeks, 1 to 52."),
            ))) { a.editProgram(it.str("name"), it.str("description"), it.int("weeks")) },
        CoachTool("edit_program_day", "Rename a program day or change its focus. Get day_id from get_program.",
            Schema.obj(mapOf("day_id" to Schema.str("From get_program."), "name" to Schema.str("New name."), "focus" to Schema.str("New focus.")), listOf("day_id"))) {
            a.editProgramDay(it.req("day_id"), it.str("name"), it.str("focus"))
        },
        CoachTool("add_program_slot", "Add an exercise to a program day. To add or remove whole days, use save_program.",
            Schema.obj(mapOf(
                "day_id" to Schema.str("From get_program."),
                "exercise_id" to Schema.str("Library id."),
                "sets" to Schema.int("Working sets, 1 to 10."),
                "rep_low" to Schema.int("Bottom of rep range."),
                "rep_high" to Schema.int("Top of rep range."),
                "notes" to Schema.str("Optional cue."),
                "position" to Schema.int("0-based place in the day; omit to add it last."),
            ), listOf("day_id", "exercise_id", "sets", "rep_low", "rep_high"))) {
            a.addProgramSlot(it.req("day_id"), it.req("exercise_id"), it.int("sets") ?: 3, it.int("rep_low") ?: 8, it.int("rep_high") ?: 12, it.str("notes") ?: "", it.int("position"))
        },
        CoachTool("remove_program_slot", "Remove an exercise from a program day. Get slot_id from get_program.",
            Schema.obj(mapOf("slot_id" to Schema.str("From get_program.")), listOf("slot_id"))) { a.removeProgramSlot(it.req("slot_id")) },
        CoachTool("set_location", "Switch where the user is training; the plan re-substitutes exercises for that equipment.",
            Schema.obj(mapOf("location" to Schema.enumOf("Location.", listOf("GYM", "HOME"))), listOf("location")), strict = true) { a.setLocation(it.loc("location")!!) },
        CoachTool("start_workout", "Start today's workout and open the workout screen. Use location BODYWEIGHT for a one-off no-equipment workout (travel, hotel, park); it's logged like any other. For a workout that isn't one of the program's days, use start_one_off_workout. Pass energy and soreness when the user tells you how they feel; low energy or high soreness trims sets or loads, as the Today check-in does.",
            Schema.obj(mapOf(
                "location" to Schema.enumOf("Location; omit for the current one.", locations),
                "day_id" to Schema.str("A program day from get_program; omit for the next day in rotation."),
                "energy" to Schema.int("1 drained to 5 great."),
                "soreness" to Schema.int("1 none to 5 very sore."),
            )), strict = true) { a.startWorkout(it.loc("location"), it.str("day_id"), it.int("energy"), it.int("soreness")) },
        CoachTool("start_one_off_workout", "Start a workout that isn't one of the program's days: an extra session this week, an arms day, a quick conditioning circuit. The program doesn't change and its rotation doesn't move; weights come from each lift's history like any workout. Every exercise_id must come from search_exercises. Pick exercises that fit the user's profile, favouring muscles get_muscle_recovery shows as recovered.",
            Schema.obj(mapOf(
                "name" to Schema.str("Workout name, e.g. 'Extra: Arms'."),
                "exercises" to Schema.arr("Exercises in order.", Schema.obj(mapOf(
                    "exercise_id" to Schema.str("Library id."),
                    "sets" to Schema.int("Working sets, 1 to 10."),
                    "rep_low" to Schema.int("Bottom of the rep range (seconds for holds and carries)."),
                    "rep_high" to Schema.int("Top of the rep range."),
                ), listOf("exercise_id", "sets", "rep_low", "rep_high"))),
                "location" to Schema.enumOf("Location; omit for the current one.", locations),
                "energy" to Schema.int("1 drained to 5 great."),
                "soreness" to Schema.int("1 none to 5 very sore."),
            ), listOf("name", "exercises")), strict = true) {
            a.startOneOffWorkout(it.req("name"), it.oneOffExercises(), it.loc("location"), it.int("energy"), it.int("soreness"))
        },
        CoachTool("log_set", "Log a set in the live workout, or add a missed set to a finished one (session_exercise_id from get_workout). Weight is in the user's units (0 for bodyweight); for holds and carries reps means seconds.",
            Schema.obj(mapOf(
                "session_exercise_id" to Schema.str("From get_live_workout or get_workout."),
                "weight" to Schema.num("Weight in the user's units."),
                "reps" to Schema.int("Reps completed."),
                "rpe" to Schema.int("Effort 1 to 10, if the user said."),
                "warmup" to Schema.bool("True for a warm-up set."),
            ), listOf("session_exercise_id", "weight", "reps")), strict = true) {
            a.logSet(it.req("session_exercise_id"), it.num("weight") ?: 0.0, it.int("reps") ?: 0, it.int("rpe"), it.bool("warmup") ?: false)
        },
        CoachTool("edit_set", "Correct a logged set in any workout. Get set_id from get_live_workout or get_workout.",
            Schema.obj(mapOf(
                "set_id" to Schema.str("Set id."), "weight" to Schema.num("Weight in the user's units."),
                "reps" to Schema.int("Reps."), "rpe" to Schema.int("Effort 1 to 10; 0 clears it."),
                "warmup" to Schema.bool("True makes it a warm-up set, false a working set."),
            ), listOf("set_id")), strict = true) { a.editSet(it.req("set_id"), it.num("weight"), it.int("reps"), it.int("rpe"), it.bool("warmup")) },
        CoachTool("swap_exercise", "Swap an exercise in the live workout for the rest of the session. Sets already done stay recorded under the original exercise.",
            Schema.obj(mapOf("session_exercise_id" to Schema.str("From get_live_workout."), "exercise_id" to Schema.str("Replacement from find_alternatives.")),
                listOf("session_exercise_id", "exercise_id")), strict = true) { a.swapExercise(it.req("session_exercise_id"), it.req("exercise_id")) },
        CoachTool("compress_workout", "Trim the rest of the live workout to fit the time left: drops accessories first, then extra sets of main lifts. Finished sets are never touched.",
            Schema.obj(mapOf("minutes_left" to Schema.int("Minutes the user has left.")), listOf("minutes_left")), strict = true) { a.compressWorkout(it.int("minutes_left") ?: 20) },
        CoachTool("finish_workout", "End and save the live workout, write it to Health Connect and show the summary. The user confirms first.",
            Schema.obj(emptyMap()), needsConfirmation = true, strict = true) { a.finishWorkout() },
        CoachTool("abandon_workout", "Abandon the live workout without saving it: nothing logged in it counts toward history or progress. The user confirms first. To stop early but keep what was logged, use finish_workout instead.",
            Schema.obj(emptyMap()), needsConfirmation = true) { a.abandonWorkout() },
        CoachTool("log_activity", "Log a class or cardio session the user already did (yoga, cycling, pilates and so on). It counts toward their streak and is saved to Health Connect.",
            Schema.obj(mapOf(
                "type" to Schema.enumOf("Kind of class.", com.swoll.app.domain.ActivityType.entries.map { it.name }),
                "minutes" to Schema.int("Duration in minutes, 5 to 600."),
                "days_ago" to Schema.int("0 for today (default), 1 for yesterday, up to 30."),
            ), listOf("type", "minutes"))) {
            a.logActivity(com.swoll.app.domain.ActivityType.valueOf(it.req("type")), it.int("minutes") ?: 60, it.int("days_ago") ?: 0)
        },
        CoachTool("delete_set", "Delete one logged set from any workout. Get set_id from get_live_workout or get_workout.",
            Schema.obj(mapOf("set_id" to Schema.str("Set id.")), listOf("set_id"))) { a.deleteSet(it.req("set_id")) },
        CoachTool("mark_warmup_done", "Mark the live workout's warm-up as done.", Schema.obj(emptyMap())) { a.markWarmupDone() },
        CoachTool("get_workout", "Read one workout, live or finished, with session_exercise_id and set_id values. Call before editing a past workout.",
            Schema.obj(mapOf("session_id" to Schema.str("From list_workouts.")), listOf("session_id"))) { a.workout(it.req("session_id")) },
        CoachTool("edit_workout", "Change a workout's name, notes or location, or a finished workout's date, start time or duration. Its sets move with it, and calories and Health Connect are updated. Only include what changes.",
            Schema.obj(mapOf(
                "session_id" to Schema.str("From list_workouts."),
                "name" to Schema.str("New name."),
                "date" to Schema.str("YYYY-MM-DD; keeps the time of day."),
                "start_time" to Schema.str("HH:MM, 24-hour local time."),
                "duration_minutes" to Schema.int("Length in minutes, 1 to 600."),
                "notes" to Schema.str("Notes; empty string clears them."),
                "location" to Schema.enumOf("Where it happened.", locations),
            ), listOf("session_id"))) {
            a.editWorkout(it.req("session_id"), it.str("name"), it.str("date"), it.str("start_time"), it.int("duration_minutes"), it.str("notes"), it.loc("location"))
        },
        CoachTool("add_workout_exercise", "Add an exercise to the live workout or a finished one. Then log its sets with log_set.",
            Schema.obj(mapOf(
                "session_id" to Schema.str("From list_workouts or get_live_workout."),
                "exercise_id" to Schema.str("Library id."),
                "sets" to Schema.int("Target sets, 1 to 10."),
                "rep_low" to Schema.int("Bottom of rep range."),
                "rep_high" to Schema.int("Top of rep range."),
                "weight" to Schema.num("Target weight in the user's units; omit for bodyweight."),
                "warmup_sets" to Schema.arr(warmupSetsDescription, warmupSet),
            ), listOf("session_id", "exercise_id", "sets", "rep_low", "rep_high"))) {
            a.addWorkoutExercise(it.req("session_id"), it.req("exercise_id"), it.int("sets") ?: 3, it.int("rep_low") ?: 8, it.int("rep_high") ?: 12, it.num("weight"), it.warmups("warmup_sets"))
        },
        CoachTool("edit_workout_exercise", "Change an exercise in the live or a finished workout: target sets, rep range, target weight, warm-up sets, or its place in the order. Only include what changes.",
            Schema.obj(mapOf(
                "session_exercise_id" to Schema.str("From get_live_workout or get_workout."),
                "sets" to Schema.int("Target sets, 0 to 10."),
                "rep_low" to Schema.int("Bottom of rep range."),
                "rep_high" to Schema.int("Top of rep range."),
                "weight" to Schema.num("Target weight in the user's units."),
                "warmup_sets" to Schema.arr(warmupSetsDescription, warmupSet),
                "position" to Schema.int("0-based place in the workout's order; the others shift to make room."),
            ), listOf("session_exercise_id"))) {
            a.editWorkoutExercise(it.req("session_exercise_id"), it.int("sets"), it.int("rep_low"), it.int("rep_high"), it.num("weight"), it.warmups("warmup_sets"), it.int("position"))
        },
        CoachTool("remove_workout_exercise", "Remove an exercise and all its logged sets from a workout. The user confirms first.",
            Schema.obj(mapOf("session_exercise_id" to Schema.str("From get_live_workout or get_workout.")), listOf("session_exercise_id")), needsConfirmation = true) {
            a.removeWorkoutExercise(it.req("session_exercise_id"))
        },
        CoachTool("list_workouts", "List finished workouts, newest first, with session_id, date, sets and total weight lifted.",
            Schema.obj(mapOf("limit" to Schema.int("How many, 1 to 30. Default 10.")))) { a.listWorkouts(it.int("limit") ?: 10) },
        CoachTool("delete_workout", "Delete a finished workout from history, progress and Health Connect. Get session_id from list_workouts. The user confirms first.",
            Schema.obj(mapOf("session_id" to Schema.str("From list_workouts.")), listOf("session_id")), needsConfirmation = true) { a.deleteWorkout(it.req("session_id")) },
        CoachTool("start_rest_timer", "Start the rest countdown with lock-screen controls.",
            Schema.obj(mapOf("seconds" to Schema.int("10 to 600."), "label" to Schema.str("What's next, e.g. 'Goblet Squat set 3'.")), listOf("seconds")), strict = true) {
            a.startRestTimer(it.int("seconds") ?: 90, it.str("label") ?: "Next set")
        },
        CoachTool("set_units", "Switch weight units.",
            Schema.obj(mapOf("units" to Schema.enumOf("Units.", listOf("lb", "kg"))), listOf("units")), strict = true) { a.setUnits(if (it.str("units") == "kg") Units.KG else Units.LB) },
        CoachTool("open_screen", "Navigate the app to a screen.",
            Schema.obj(mapOf("screen" to Schema.enumOf("Screen.", screens)), listOf("screen")), strict = true) { a.openScreen(it.req("screen")) },
    )

    override val byName: Map<String, CoachTool> = all.associateBy { it.name }

    /** One line for a confirm card, from the tool and its input. */
    override suspend fun describe(tool: CoachTool, input: JsonObject): String = when (tool.name) {
        "save_program" -> runCatching { input.programSpec() }.getOrNull()?.let { p ->
            "Replace your program with \"${p.name}\": ${p.days.size} days a week for ${p.weeks} weeks (" +
                p.days.joinToString("; ") { d -> "${d.name}: ${d.slots.size} exercises" } + ")."
        } ?: "Replace your program."
        "finish_workout" -> "Finish and save this workout with what you've logged so far."
        "abandon_workout" -> a.liveWorkoutName()?.let { "Abandon \"$it\"? Nothing logged in it will be saved." } ?: "Abandon the workout in progress."
        "remove_workout_exercise" -> a.describeWorkoutExercise(input.str("session_exercise_id"))?.let { "Remove $it?" }
            ?: "Remove an exercise from a workout. (Swoll couldn't find it; approving will fail safely.)"
        "delete_workout" -> a.describeWorkout(input.str("session_id"))?.let { "Delete $it? It's removed from your history, progress and Health Connect." }
            ?: "Delete a workout. (Swoll couldn't find it; approving will fail safely.)"
        else -> tool.name
    }
}

private fun JsonObject.req(k: String): String = requireNotNull(str(k)) { "$k is required" }
private fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull
private fun JsonObject.num(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull
private fun JsonObject.bool(k: String): Boolean? = (this[k] as? JsonPrimitive)?.booleanOrNull
private fun JsonObject.loc(k: String): Location? = str(k)?.let(Location::valueOf)
private fun JsonObject.drills(k: String): List<com.swoll.app.domain.WarmupDrill>? = (this[k] as? JsonArray)?.map { d ->
    val o = d.jsonObject
    com.swoll.app.domain.WarmupDrill(o.req("name"), requireNotNull(o.int("seconds")) { "seconds is required" }, o.str("cue") ?: "")
}
private fun JsonObject.warmups(k: String): List<WarmupInput>? = (this[k] as? JsonArray)?.map { d ->
    val o = d.jsonObject
    WarmupInput(o.num("weight") ?: 0.0, requireNotNull(o.int("reps")) { "reps is required" })
}
private fun JsonObject.equipment(k: String): Set<Equipment>? =
    (this[k] as? JsonArray)?.map { Equipment.valueOf(it.jsonPrimitive.content) }?.toSet()

internal fun JsonObject.oneOffExercises(): List<SlotSpec> = getValue("exercises").jsonArray.map { e ->
    val o = e.jsonObject
    SlotSpec(o.req("exercise_id"), o.int("sets") ?: 3, o.int("rep_low") ?: 8, o.int("rep_high") ?: 12)
}

internal fun JsonObject.programSpec(): ProgramSpec = ProgramSpec(
    name = req("name"),
    description = str("description") ?: "",
    weeks = int("weeks") ?: 8,
    days = getValue("days").jsonArray.map { d ->
        val day = d.jsonObject
        DaySpec(
            name = day.req("name"), focus = day.str("focus") ?: "",
            slots = day.getValue("slots").jsonArray.map { s ->
                val o = s.jsonObject
                SlotSpec(o.req("exercise_id"), o.int("sets") ?: 3, o.int("rep_low") ?: 8, o.int("rep_high") ?: 12, o.str("notes") ?: "")
            },
        )
    },
)
