package com.swoll.app.data.db

import androidx.room.TypeConverter
import com.swoll.app.domain.Equipment
import com.swoll.app.domain.Muscle
import kotlinx.serialization.json.Json

class Converters {
    private val json = Json

    @TypeConverter fun musclesToString(v: List<Muscle>): String = json.encodeToString(v)
    @TypeConverter fun stringToMuscles(v: String): List<Muscle> = json.decodeFromString(v)

    @TypeConverter fun equipmentToString(v: Set<Equipment>): String = json.encodeToString(v)
    @TypeConverter fun stringToEquipment(v: String): Set<Equipment> = json.decodeFromString(v)

    @TypeConverter fun stringsToString(v: List<String>): String = json.encodeToString(v)
    @TypeConverter fun stringToStrings(v: String): List<String> = json.decodeFromString(v)
}
