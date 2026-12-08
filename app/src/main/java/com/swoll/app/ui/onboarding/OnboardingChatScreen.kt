package com.swoll.app.ui.onboarding

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.swoll.app.SwollApp
import com.swoll.app.coach.CoachRepository
import com.swoll.app.ui.coach.CoachChat

@Composable
fun OnboardingChatScreen(onDone: () -> Unit, onNeedKey: () -> Unit, modifier: Modifier = Modifier) {
    val app = LocalContext.current.applicationContext as SwollApp
    val profile by app.container.profile.observe().collectAsState(null)
    Column(modifier.fillMaxSize()) {
        CoachChat(
            conversation = CoachRepository.ONBOARDING, screen = "onboarding", quickPrompts = emptyList(),
            onNeedKey = onNeedKey, modifier = Modifier.weight(1f),
            opener = "Hi Coach, I'm new to lifting and want to get set up.",
        )
        if (profile?.onboarded == true) {
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth().padding(12.dp)) { Text("Go to today's workout") }
        }
    }
}
