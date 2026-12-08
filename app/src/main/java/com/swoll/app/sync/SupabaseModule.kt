package com.swoll.app.sync

import com.swoll.app.data.repo.SyncConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.serialization.json.JsonObject

/** Supabase client for the user's existing project; only swoll_* tables are touched. */
class SupabaseModule(private val config: SyncConfig) : SyncRemote {
    val client: SupabaseClient = createSupabaseClient(config.url, config.anonKey) {
        install(Auth)
        install(Postgrest)
    }

    suspend fun signIn(email: String, password: String) {
        client.auth.signInWith(Email) { this.email = email; this.password = password }
    }

    suspend fun signUp(email: String, password: String) {
        client.auth.signUpWith(Email) { this.email = email; this.password = password }
    }

    suspend fun signOut() = client.auth.signOut()

    suspend fun currentEmail(): String? {
        client.auth.awaitInitialization()
        return client.auth.currentUserOrNull()?.email
    }

    override suspend fun userId(): String {
        client.auth.awaitInitialization()
        return requireNotNull(client.auth.currentUserOrNull()?.id) { "Sign in to sync" }
    }

    override suspend fun upsert(table: String, rows: List<JsonObject>) {
        rows.chunked(500).forEach { chunk -> client.from(table).upsert(chunk) { onConflict = "user_id,id" } }
    }

    /** Paged: PostgREST caps each response, and a restore can be thousands of sets. */
    override suspend fun changedSince(table: String, since: Long): List<JsonObject> {
        val out = mutableListOf<JsonObject>()
        var from = 0L
        while (true) {
            val page = client.from(table).select {
                filter { gt("updated_at", since) }
                order("updated_at", Order.ASCENDING)
                order("id", Order.ASCENDING)
                range(from, from + PAGE - 1)
            }.decodeList<JsonObject>()
            out += page
            if (page.size < PAGE) return out
            from += PAGE
        }
    }

    private companion object { const val PAGE = 500L }
}
