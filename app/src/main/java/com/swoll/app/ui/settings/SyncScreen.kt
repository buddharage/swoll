package com.swoll.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.swoll.app.SwollApp
import com.swoll.app.ui.common.SectionCard
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun SyncScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = (LocalContext.current.applicationContext as SwollApp).container
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var anon by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var signedIn by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var last by remember { mutableStateOf<Long?>(null) }

    suspend fun refresh() {
        c.settings.config()?.let { url = it.url; anon = it.anonKey }
        signedIn = runCatching { c.sync.supabase()?.currentEmail() }.getOrNull()
        last = c.settings.lastSync.first()
    }
    fun act(label: String, block: suspend () -> String) = scope.launch {
        status = "$label..."
        status = runCatching { block() }.getOrElse { it.message ?: it.toString() }
        refresh()
    }
    LaunchedEffect(Unit) { refresh() }

    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Cloud sync", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Syncs your profile, program, workouts and daily recovery summary to swoll_* tables in your Supabase project. Your API key and Coach chats stay on this phone.")
        SectionCard("Project") {
            OutlinedTextField(url, { url = it }, label = { Text("Project URL (https://xxxx.supabase.co)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(anon, { anon = it }, label = { Text("Anon (publishable) key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(onClick = { act("Saving") { c.settings.setConfig(url, anon); "Saved." } }, enabled = url.isNotBlank() && anon.isNotBlank()) { Text("Save") }
        }
        SectionCard("Account") {
            if (signedIn != null) {
                Text("Signed in as $signedIn")
                OutlinedButton(onClick = { act("Signing out") { c.sync.supabase()?.signOut(); "Signed out." } }) { Text("Sign out") }
            } else {
                OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { act("Signing in") { requireNotNull(c.sync.supabase()) { "Save the project first" }.signIn(email, password); "Signed in." } }) { Text("Sign in") }
                    OutlinedButton(onClick = { act("Creating account") { requireNotNull(c.sync.supabase()) { "Save the project first" }.signUp(email, password); "Account created. Confirm your email if your project requires it, then sign in." } }) { Text("Create account") }
                }
            }
        }
        SectionCard("Sync") {
            Text(last?.let { "Last synced ${DateFormat.getDateTimeInstance().format(Date(it))}" } ?: "Never synced.")
            Button(onClick = { act("Syncing") { c.sync.syncNow().let { "Pushed ${it.pushed}, pulled ${it.pulled} rows." } } }, enabled = signedIn != null) { Text("Sync now") }
        }
        status?.let { Text(it) }
        OutlinedButton(onClick = onBack) { Text("Back") }
    }
}
