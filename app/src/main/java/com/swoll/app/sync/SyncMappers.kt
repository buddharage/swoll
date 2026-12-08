package com.swoll.app.sync

import kotlinx.serialization.json.JsonObject

/**
 * Local rows are camelCase JSON (kotlinx.serialization of the Room entities); Postgres columns are
 * snake_case with a user_id. Lists and sets travel as JSON arrays into jsonb columns.
 */
object SyncMappers {
    fun toSnake(s: String) = s.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").lowercase()
    fun toCamel(s: String) = s.split('_').let { parts -> parts.first() + parts.drop(1).joinToString("") { p -> p.replaceFirstChar(Char::uppercase) } }

    fun toRemote(local: JsonObject, userId: String): JsonObject =
        JsonObject(local.mapKeys { toSnake(it.key) } + ("user_id" to kotlinx.serialization.json.JsonPrimitive(userId)))

    fun toLocal(remote: JsonObject): JsonObject = JsonObject(remote.filterKeys { it != "user_id" }.mapKeys { toCamel(it.key) })
}
