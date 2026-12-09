package com.swoll.app.domain

import kotlinx.serialization.Serializable

@Serializable
enum class MovementPattern(val label: String) {
    HORIZONTAL_PUSH("Horizontal Push"),
    VERTICAL_PUSH("Vertical Push"),
    HORIZONTAL_PULL("Horizontal Pull"),
    VERTICAL_PULL("Vertical Pull"),
    SQUAT("Squat"),
    HINGE("Hinge"),
    SINGLE_LEG("Single-Leg"),
    CORE("Core"),
    CARRY("Carry"),

    /** Arms, delts, calves and other single-joint accessories; substituted by shared primary muscle. */
    ISOLATION("Accessory"),
}

@Serializable
enum class Muscle(val label: String) {
    CHEST("Chest"),
    FRONT_DELTS("Front delts"),
    SIDE_DELTS("Side delts"),
    REAR_DELTS("Rear delts"),
    TRICEPS("Triceps"),
    BICEPS("Biceps"),
    FOREARMS("Forearms"),
    UPPER_BACK("Upper back"),
    LATS("Lats"),
    TRAPS("Traps"),
    LOWER_BACK("Lower back"),
    ABS("Abs"),
    OBLIQUES("Obliques"),
    GLUTES("Glutes"),
    QUADS("Quads"),
    HAMSTRINGS("Hamstrings"),
    CALVES("Calves"),
    ADDUCTORS("Adductors"),
}

@Serializable
enum class Equipment(val label: String) {
    BARBELL("Barbell"),
    SQUAT_RACK("Squat rack"),
    BENCH("Bench"),
    DUMBBELL("Dumbbells"),
    KETTLEBELL("Kettlebell"),
    CABLE("Cable station"),
    MACHINE("Machines"),
    PULL_UP_BAR("Pull-up bar"),
    RESISTANCE_BAND("Resistance bands"),
    DIP_STATION("Dip station"),
    MAT("Exercise mat"),
}

@Serializable
enum class Location(val label: String) {
    GYM("Gym"),
    HOME("Home"),
    BODYWEIGHT("Bodyweight"),
}

/** How load is expressed for an exercise; drives increments, plate math and display. */
@Serializable
enum class LoadType {
    /** Total bar weight including the bar. */
    BARBELL,

    /** Weight of one dumbbell. */
    DUMBBELL,
    KETTLEBELL,
    MACHINE,
    CABLE,

    /** No external load; progress with reps. */
    BODYWEIGHT,

    /** Band tension isn't measured; progress with reps or a heavier band. */
    BAND,

    /** Holds and carries progress by seconds or distance; weight is optional. */
    TIMED,
}

@Serializable
enum class Units { LB, KG }

/** Classes and cardio logged as a whole session. MET values are Compendium of Physical Activities estimates. */
@Serializable
enum class ActivityType(val label: String, val met: Double) {
    YOGA("Yoga", 2.5),
    CYCLING("Cycling / spin", 7.0),
    PILATES("Pilates", 3.0),
    HIIT("HIIT / bootcamp", 8.0),
    RUNNING("Running", 9.0),
    WALKING("Walking", 3.5),
    SWIMMING("Swimming", 6.0),
    DANCE("Dance", 6.5),
    BOXING("Boxing / kickboxing", 7.5),
    OTHER("Other", 4.0),
}

@Serializable
enum class Sex(val label: String) { MALE("Male"), FEMALE("Female") }

@Serializable
enum class ReadinessScale(val label: String) {
    NORMAL("Full session"),
    REDUCE_SETS("One fewer set per exercise"),
    REDUCE_LOAD("One fewer set and 10% lighter loads"),
}

@Serializable
enum class ProgramSource { STARTER, COACH, USER }

object EquipmentDefaults {
    val GYM: Set<Equipment> = Equipment.entries.toSet()
    val HOME: Set<Equipment> = setOf(
        Equipment.DUMBBELL, Equipment.BENCH, Equipment.PULL_UP_BAR,
        Equipment.RESISTANCE_BAND, Equipment.MAT,
    )
    val BODYWEIGHT: Set<Equipment> = emptySet()

    fun forLocation(location: Location): Set<Equipment> = when (location) {
        Location.GYM -> GYM
        Location.HOME -> HOME
        Location.BODYWEIGHT -> BODYWEIGHT
    }
}

const val LB_PER_KG = 2.2046226218

fun kgToUnit(kg: Double, units: Units): Double = if (units == Units.LB) kg * LB_PER_KG else kg
fun unitToKg(value: Double, units: Units): Double = if (units == Units.LB) value / LB_PER_KG else value
