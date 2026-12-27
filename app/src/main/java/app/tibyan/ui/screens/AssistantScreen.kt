package app.tibyan.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tibyan.ui.AssistantViewModel
import app.tibyan.ui.components.Muted
import app.tibyan.ui.components.TopBar
import app.tibyan.ui.theme.LocalHideAmounts

@Composable
fun AssistantScreen(onBack: (() -> Unit)? = null, vm: AssistantViewModel = hiltViewModel()) {
    val msgs by vm.messages.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    val list = rememberLazyListState()
    val hidden = LocalHideAmounts.current
    LaunchedEffect(msgs.size) { list.animateScrollToItem((msgs.size - 1).coerceAtLeast(0)) }

    Scaffold(topBar = { TopBar("اسأل تِبيان", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().imePadding()) {
            LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(msgs) { _, m ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.fromUser) Arrangement.Start else Arrangement.End) {
                        Column(
                            Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(20.dp))
                                .background(if (m.fromUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                                .padding(14.dp)
                        ) {
                            val text = if (hidden && !m.fromUser) m.text.replace(Regex("\\u2066[^\\u2069]*\\u2069"), "••••") else m.text
                            Text(text, color = if (m.fromUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
                            m.basis?.let { Spacer(Modifier.height(6.dp)); Muted("المصدر: $it") }
                        }
                    }
                }
                if (busy) item { Muted("يحلل بياناتك على الجهاز…") }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Follow-ups proposed by the last answer, so the conversation can continue with one tap.
                val follow = msgs.lastOrNull { !it.fromUser }?.suggestions.orEmpty()
                follow.ifEmpty { listOf("كيف وضعي هذا الشهر؟", "انصحني", "كم صرفت اليوم؟") }.forEach {
                    SuggestionChip(onClick = { vm.ask(it) }, label = { Text(it) })
                }
            }
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    input, { input = it }, Modifier.weight(1f), placeholder = { Text("اسأل عن أموالك…") },
                    shape = RoundedCornerShape(24.dp), maxLines = 3,
                )
                Spacer(Modifier.width(8.dp))
                FilledIconButton(onClick = { vm.ask(input); input = "" }, enabled = input.isNotBlank() && !busy) {
                    Icon(Icons.AutoMirrored.Filled.Send, "إرسال")
                }
            }
        }
    }
}
