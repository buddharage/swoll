package com.swoll.app.data.db

import androidx.room.TypeConverter
import com.swoll.app.domain.Equipment
import com.swoll.app.domain.Muscle
import com.swoll.app.domain.WarmupDrill
import com.swoll.app.domain.WarmupSet
import kotlinx.serialization.json.Json

class Converters {
    private val json = Json

    @TypeConverter fun jsonObjectToString(v: kotlinx.serialization.json.JsonObject): String = v.toString()
    @TypeConverter fun stringToJsonObject(v: String): kotlinx.serialization.json.JsonObject = json.parseToJsonElement(v) as kotlinx.serialization.json.JsonObject

    @TypeConverter fun musclesToString(v: List<Muscle>): String = json.encodeToString(v)
    @TypeConverter fun stringToMuscles(v: String): List<Muscle> = json.decodeFromString(v)

    @TypeConverter fun equipmentToString(v: Set<Equipment>): String = json.encodeToString(v)
    @TypeConverter fun stringToEquipment(v: String): Set<Equipment> = json.decodeFromString(v)

    @TypeConverter fun stringsToString(v: List<String>): String = json.encodeToString(v)
    @TypeConverter fun stringToStrings(v: String): List<String> = json.decodeFromString(v)

    @TypeConverter fun drillsToString(v: List<WarmupDrill>?): String? = v?.let { json.encodeToString(it) }
    @TypeConverter fun stringToDrills(v: String?): List<WarmupDrill>? = v?.let { json.decodeFromString(it) }

    @TypeConverter fun warmupSetsToString(v: List<WarmupSet>?): String? = v?.let { json.encodeToString(it) }
    @TypeConverter fun stringToWarmupSets(v: String?): List<WarmupSet>? = v?.let { json.decodeFromString(it) }
}
