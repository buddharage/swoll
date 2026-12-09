package com.swoll.app.ui.coach

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.withStyle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.swoll.app.AppContainer
import com.swoll.app.coach.CoachAgent
import com.swoll.app.coach.TurnResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.swoll.app.ui.common.appViewModel

data class ChatLine(val id: String, val fromUser: Boolean, val text: String)

class CoachViewModel(private val c: AppContainer, private val conversation: String) : ViewModel() {
    val lines: StateFlow<List<ChatLine>> = c.db.chat().observe(conversation).map { rows ->
        rows.filter { it.text.isNotBlank() && it.role in setOf(CoachAgent.ROLE_USER, CoachAgent.ROLE_ASSISTANT, CoachAgent.ROLE_ASSISTANT_TOOLS) }
            .map { ChatLine(it.id, it.role == CoachAgent.ROLE_USER, it.text) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val busy = MutableStateFlow(false)
    val confirm = MutableStateFlow<TurnResult.Confirm?>(null)
    val error = MutableStateFlow<String?>(null)
    val hasKey: Boolean get() = c.apiKeys.hasKey

    suspend fun isEmpty(): Boolean = c.db.chat().messages(conversation).isEmpty()

    fun send(text: String, screen: String) = run { c.coach.send(conversation, text, screen) }
    fun answer(approved: Boolean) = run { c.coach.confirm(conversation, approved) }
    fun reset() = viewModelScope.launch { c.coach.reset(conversation); confirm.value = null; error.value = null }

    private fun run(block: suspend () -> TurnResult) {
        if (busy.value) return
        busy.value = true; error.value = null; confirm.value = null
        viewModelScope.launch {
            when (val r = runCatching { block() }.getOrElse { TurnResult.Failed(it.message ?: "Something went wrong") }) {
                is TurnResult.Reply -> Unit
                is TurnResult.Confirm -> confirm.value = r
                is TurnResult.Failed -> error.value = r.message
            }
            busy.value = false
        }
    }
}

/** Chip label to the message it sends. */
val WORKOUT_PROMPTS = listOf(
    "Pinches" to "Something pinches or feels awkward. Give me a joint-friendly alternative.",
    "Machine taken" to "This machine or bench is taken. Swap using what's open.",
    "20 min left" to "I only have 20 minutes left. Compress the rest of today's workout.",
    "Form check" to "Check my form cues for this lift.",
)

@Composable
fun CoachChat(
    conversation: String,
    screen: String,
    quickPrompts: List<Pair<String, String>>,
    onNeedKey: () -> Unit,
    modifier: Modifier = Modifier,
    opener: String? = null,
) {
    val vm = appViewModel(key = conversation) { CoachViewModel(it, conversation) }
    val lines by vm.lines.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val confirm by vm.confirm.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) listState.animateScrollToItem(lines.size - 1) }
    // Ask the DAO, not the StateFlow: its first value is an empty list even when history exists.
    LaunchedEffect(conversation) { if (opener != null && vm.hasKey && vm.isEmpty()) vm.send(opener, screen) }

    if (!vm.hasKey) {
        Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Coach needs your Anthropic API key.", style = MaterialTheme.typography.titleMedium)
            Button(onClick = onNeedKey) { Text("Add API key") }
        }
        return
    }

    Column(modifier.imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Coach", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = vm::reset, enabled = !busy) { Text("New chat") }
        }
        LazyColumn(Modifier.weight(1f, fill = false).padding(horizontal = 12.dp), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(lines, key = { it.id }) { Bubble(it) }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(8.dp))
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp)) }
        confirm?.let { c ->
            Card(Modifier.fillMaxWidth().padding(12.dp)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Coach wants to:", style = MaterialTheme.typography.labelLarge)
                    Text(c.summary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.answer(true) }) { Text("Do it") }
                        OutlinedButton(onClick = { vm.answer(false) }) { Text("No") }
                    }
                }
            }
        }
        if (quickPrompts.isNotEmpty()) {
            LazyRow(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(quickPrompts) { (label, text) -> AssistChip(onClick = { vm.send(text, screen) }, enabled = !busy, label = { Text(label, maxLines = 1) }) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text("Ask Coach anything") }, maxLines = 4)
            Button(
                onClick = { val t = input.trim(); if (t.isNotEmpty()) { vm.send(t, screen); input = "" } },
                enabled = !busy && input.isNotBlank(), modifier = Modifier.padding(start = 8.dp),
            ) { Text("Send") }
        }
    }
}

@Composable
private fun Bubble(line: ChatLine) {
    val colors = MaterialTheme.colorScheme
    // Text colour is set from the same pair as the background; inheriting it gave white text on light bubbles.
    val (bg, fg) = if (line.fromUser) colors.primary to colors.onPrimary else colors.surfaceVariant to colors.onSurfaceVariant
    Box(Modifier.fillMaxWidth(), contentAlignment = if (line.fromUser) Alignment.CenterEnd else Alignment.CenterStart) {
        Text(
            if (line.fromUser) androidx.compose.ui.text.AnnotatedString(line.text) else renderMarkdown(line.text),
            color = fg,
            modifier = Modifier.widthIn(max = 320.dp)
                .background(bg, RoundedCornerShape(14.dp))
                .padding(12.dp),
        )
    }
}

/**
 * The few markdown pieces Coach uses on a phone: bold, italics, headings and bullets.
 * Anything else shows as written.
 */
internal fun renderMarkdown(text: String): androidx.compose.ui.text.AnnotatedString = androidx.compose.ui.text.buildAnnotatedString {
    val bold = androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
    val italic = androidx.compose.ui.text.SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
    text.lines().forEachIndexed { i, raw ->
        if (i > 0) append('\n')
        var line = raw
        val heading = Regex("^#{1,6}\\s+").find(line)
        if (heading != null) line = line.substring(heading.range.last + 1)
        Regex("^(\\s*)[-*+]\\s+").find(line)?.let { line = it.groupValues[1] + "• " + line.substring(it.range.last + 1) }
        if (heading != null) pushStyle(bold)
        var rest = line
        val inline = Regex("\\*\\*(.+?)\\*\\*|__(.+?)__|(?<![*\\w])\\*(?!\\s)(.+?)(?<!\\s)\\*(?![*\\w])")
        while (true) {
            val m = inline.find(rest) ?: break
            append(rest.substring(0, m.range.first))
            val (b1, b2, it1) = m.destructured
            if (it1.isNotEmpty()) withStyle(italic) { append(it1) } else withStyle(bold) { append(b1.ifEmpty { b2 }) }
            rest = rest.substring(m.range.last + 1)
        }
        append(rest)
        if (heading != null) pop()
    }
}
