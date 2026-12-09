package com.swoll.app.health

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HealthDaysTest {
    /** A read permission missing from the manifest is silently never granted, so its metric never shows up. */
    @Test fun everyReadPermissionIsDeclared() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val missing = HealthConnectManager.PERMISSIONS.filter { "\"$it\"" !in manifest }
        assertTrue("Missing from AndroidManifest.xml: $missing", missing.isEmpty())
    }

    @Test fun leavesOutReproductiveAndSexualHealth() {
        val names = HealthConnectManager.READ_TYPES.map { it.simpleName!! }
        listOf("MenstruationFlowRecord", "MenstruationPeriodRecord", "OvulationTestRecord", "CervicalMucusRecord",
            "IntermenstrualBleedingRecord", "SexualActivityRecord", "BasalBodyTemperatureRecord").forEach {
            assertTrue("$it must not be read", it !in names)
        }
    }

    @Test fun mergeKeepsStoredValuesOnlyForMetricsThatFailed() {
        val stored = buildJsonObject { put("steps", 100.0); put("spo2_pct", 96.0); put("water_l", 1.0) }
        val fresh = buildJsonObject { put("steps", 5682.0) }
        val merged = HealthDays.merge(fresh, stored, failedKeys = setOf("spo2_pct"))
        assertEquals(buildJsonObject { put("spo2_pct", 96.0); put("steps", 5682.0) }, merged)
        assertEquals(fresh, HealthDays.merge(fresh, null, setOf("spo2_pct")))
    }

    @Test fun toJsonKeepsNumbersAndSessionLists() {
        val session = buildJsonObject { put("type", "running"); put("minutes", 30) }
        val json = HealthDays.toJson(mapOf("steps" to 5682.0, "exercise_sessions" to listOf(session)))
        assertEquals(JsonPrimitive(5682.0), json["steps"])
        assertEquals(JsonArray(listOf(session)), json["exercise_sessions"])
    }
}
