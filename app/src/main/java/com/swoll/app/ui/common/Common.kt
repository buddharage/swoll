package com.swoll.app.ui.common

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.swoll.app.AppContainer
import com.swoll.app.SwollApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
inline fun <reified VM : ViewModel> appViewModel(key: String? = null, crossinline create: (AppContainer) -> VM): VM {
    val app = LocalContext.current.applicationContext as SwollApp
    return viewModel(key = key, factory = viewModelFactory { initializer { create(app.container) } })
}

/** Accent per movement family: pushes orange, pulls teal, legs violet, core and accessories neutral. */
@Composable
fun patternColor(p: com.swoll.app.domain.MovementPattern): androidx.compose.ui.graphics.Color {
    val c = MaterialTheme.colorScheme
    return when (p) {
        com.swoll.app.domain.MovementPattern.HORIZONTAL_PUSH, com.swoll.app.domain.MovementPattern.VERTICAL_PUSH -> c.primary
        com.swoll.app.domain.MovementPattern.HORIZONTAL_PULL, com.swoll.app.domain.MovementPattern.VERTICAL_PULL -> c.secondary
        com.swoll.app.domain.MovementPattern.SQUAT, com.swoll.app.domain.MovementPattern.HINGE, com.swoll.app.domain.MovementPattern.SINGLE_LEG -> c.tertiary
        else -> c.outline
    }
}

/** A card with a coloured bar down its left edge. */
@Composable
fun AccentCard(accent: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(modifier.fillMaxWidth()) {
        Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
            androidx.compose.foundation.layout.Box(
                Modifier.width(6.dp).fillMaxHeight().background(accent),
            )
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
        }
    }
}

@Composable
fun ScreenTitle(text: String) {
    Text(text, style = MaterialTheme.typography.headlineMedium)
}

/** A pushed screen: a top bar with a back arrow over scrolling content. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SubScreen(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(modifier) {
        androidx.compose.material3.TopAppBar(
            title = { Text(title) },
            navigationIcon = {
                androidx.compose.material3.IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                }
            },
            // The Scaffold's padding already clears the status bar.
            windowInsets = androidx.compose.foundation.layout.WindowInsets(0),
        )
        Column(
            Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/** Odometer roll: a rising number comes up from below, a falling one drops in from above. */
fun rollTransform(up: Boolean): androidx.compose.animation.ContentTransform =
    (slideInVertically { if (up) it else -it } + fadeIn()) togetherWith (slideOutVertically { if (up) -it else it } + fadeOut())

@Composable
fun SectionCard(title: String? = null, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

/** A number with big +/- buttons, sized for sweaty thumbs. */
@Composable
fun Stepper(
    label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit, modifier: Modifier = Modifier,
    /** When set, tapping the number opens a field to type it in. */
    onEntered: ((Double) -> Unit)? = null,
    decimals: Boolean = false,
) {
    var typing by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton(onClick = onMinus, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.Remove, "Decrease $label") }
            val tap = if (onEntered != null) Modifier.clickable(onClickLabel = "Type $label") { typing = true } else Modifier
            AnimatedContent(
                value,
                transitionSpec = { rollTransform((targetState.toDoubleOrNull() ?: 0.0) >= (initialState.toDoubleOrNull() ?: 0.0)) },
                contentAlignment = Alignment.Center,
                label = "stepper",
                modifier = tap.padding(horizontal = 12.dp, vertical = 8.dp),
            ) { Text(it, style = MaterialTheme.typography.headlineSmall) }
            FilledTonalIconButton(onClick = onPlus, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.Add, "Increase $label") }
        }
    }
    if (typing && onEntered != null) NumberEntryDialog(label, value, decimals, onDismiss = { typing = false }) { onEntered(it); typing = false }
}

@Composable
private fun NumberEntryDialog(label: String, initial: String, decimals: Boolean, onDismiss: () -> Unit, onDone: (Double) -> Unit) {
    var text by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(initial, androidx.compose.ui.text.TextRange(0, initial.length)))
    }
    val focus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    val parsed = text.text.replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 && (decimals || it % 1.0 == 0.0) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(label.replaceFirstChar { it.uppercase() }) },
        text = {
            androidx.compose.material3.OutlinedTextField(
                text, { text = it }, singleLine = true, isError = parsed == null,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = if (decimals) androidx.compose.ui.text.input.KeyboardType.Decimal else androidx.compose.ui.text.input.KeyboardType.Number,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                ),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { parsed?.let(onDone) }),
                modifier = Modifier.focusRequester(focus),
            )
            // Inside the dialog's content so the field is attached before it asks for focus.
            androidx.compose.runtime.LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { parsed?.let(onDone) }, enabled = parsed != null) { Text("Set") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun AssetImage(path: String, contentDescription: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bitmap: ImageBitmap? by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.assets.open(path).use { BitmapFactory.decodeStream(it).asImageBitmap() } }.getOrNull()
        }
    }
    bitmap?.let {
        Image(it, contentDescription, modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
    }
}
