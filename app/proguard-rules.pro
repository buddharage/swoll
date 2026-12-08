# Libraries used here (Anthropic SDK, Room, kotlinx.serialization, Ktor, supabase-kt) ship their own consumer rules.
# Only app-specific rules belong in this file.

# OpenTelemetry (pulled in by the Anthropic SDK) references this compile-time-only annotation.
-dontwarn com.google.auto.value.AutoValue
