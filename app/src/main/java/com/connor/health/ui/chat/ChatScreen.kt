package com.connor.health.ui.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.connor.health.data.ChatMessage
import com.connor.health.data.StagedAttachment
import com.mikepenz.markdown.m3.Markdown

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(modifier: Modifier = Modifier, vm: ChatViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) vm.addAttachments(uris)
    }

    DisposableEffect(Unit) {
        vm.setChatVisible(true)
        onDispose { vm.setChatVisible(false) }
    }

    LaunchedEffect(state.messages.size, state.outbox.size, state.generating) {
        val extra = state.outbox.size + (if (state.generating) 1 else 0)
        val last = state.messages.lastIndex + extra
        if (state.messages.isNotEmpty() || extra > 0) {
            listState.animateScrollToItem(last)
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(state.title.ifBlank { "food-log" }) },
                actions = {
                    if (state.generating) {
                        IconButton(onClick = vm::stop) {
                            Icon(Icons.Filled.Stop, "Stop")
                        }
                    }
                    IconButton(onClick = vm::newConversation, enabled = !state.busy) {
                        Icon(Icons.Filled.Add, "New conversation")
                    }
                },
            )
        },
        bottomBar = {
            Column(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                    .imePadding()
                    .navigationBarsPadding(),
            ) {
                if (state.attachments.isNotEmpty()) {
                    AttachmentChips(state.attachments, vm::removeAttachment)
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { pickFiles.launch("*/*") }) {
                        Icon(Icons.Filled.AttachFile, contentDescription = "Attach")
                    }
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier.weight(1f),
                        placeholder = {
                            Text(if (state.busy) "Queue a follow-up…" else "Message food-log…")
                        },
                        maxLines = 4,
                        shape = RoundedCornerShape(22.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    val canSend = draft.isNotBlank() || state.attachments.isNotEmpty()
                    IconButton(
                        onClick = {
                            vm.send(draft)
                            draft = ""
                        },
                        enabled = canSend,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, "Send")
                    }
                }
            }
        },
    ) { inner ->
        Box(Modifier.padding(inner).fillMaxSize()) {
            when {
                state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.error != null && state.messages.isEmpty() -> Text(
                    state.error!!, Modifier.align(Alignment.Center).padding(24.dp),
                    color = MaterialTheme.colorScheme.error,
                )
                else -> {
                    Column(Modifier.fillMaxSize()) {
                        if (state.messages.isEmpty()) {
                            Text(
                                "Tell the assistant what you ate, or ask it to add a food to the library.",
                                Modifier.fillMaxWidth().padding(24.dp).align(Alignment.CenterHorizontally),
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                            )
                        }
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            state = listState,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                horizontal = 12.dp, vertical = 8.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(state.messages, key = { it.id }) { msg -> MessageBubble(msg) }
                            if (state.generating) {
                                item { TypingBubble() }
                            }
                            items(state.outbox, key = { it.id }) { q ->
                                QueuedBubble(q.text) { vm.cancelQueued(q.id) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(msg: ChatMessage) {
    val isUser = msg.role == "user"
    val isSystem = msg.role == "system"
    val bg = when {
        isUser -> MaterialTheme.colorScheme.primaryContainer
        isSystem -> MaterialTheme.colorScheme.surfaceVariant
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = if (isUser) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    // Agent replies are Markdown (code blocks etc.) — give them as much room
    // as messenger does; user bubbles stay compact.
    val maxW = if (isUser) 320.dp else LocalConfiguration.current.screenWidthDp.dp * 0.8f
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .widthIn(max = maxW)
                .clip(
                    RoundedCornerShape(
                        topStart = 16.dp, topEnd = 16.dp,
                        bottomEnd = if (isUser) 4.dp else 16.dp,
                        bottomStart = if (isUser) 16.dp else 4.dp,
                    )
                )
                .background(bg)
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .align(if (isUser) Alignment.End else Alignment.Start),
        ) {
            if (msg.role == "assistant") {
                AssistantBubbleContent(msg.text, fg)
            } else {
                SelectionContainer {
                    Text(
                        text = msg.text.ifBlank { "(no text)" },
                        color = fg,
                        fontSize = 14.sp,
                        fontWeight = if (isSystem) FontWeight.Medium else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

/** Renders an agent reply as Markdown (headings, lists, code blocks, links,
 *  inline formatting) — same as messenger. The Markdown composable
 *  inherits its body colour from [LocalContentColor], and a SelectionContainer
 *  keeps the whole reply copyable. */
@Composable
private fun AssistantBubbleContent(text: String, color: Color) {
    CompositionLocalProvider(LocalContentColor provides color) {
        SelectionContainer {
            Markdown(content = text.ifBlank { "(no text)" }, modifier = Modifier)
        }
    }
}

@Composable
private fun TypingBubble() {
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalArrangement = Arrangement.Start,
    ) {
        Box(
            Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            CircularProgressIndicator(
                Modifier.height(16.dp).width(16.dp),
                strokeWidth = 2.dp,
            )
        }
    }
}

/** A user follow-up accepted while the agent was busy — not sent yet. Shows
 *  the text as a normal right-aligned user bubble plus a small "Queued" tag
 *  with a cancel affordance. */
@Composable
private fun QueuedBubble(text: String, onCancel: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Box(
            Modifier
                .widthIn(max = 320.dp)
                .align(Alignment.End)
                .clip(
                    RoundedCornerShape(
                        topStart = 16.dp, topEnd = 16.dp,
                        bottomEnd = 4.dp, bottomStart = 16.dp,
                    )
                )
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(
                text = text.ifBlank { "(no text)" },
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                fontSize = 14.sp,
            )
        }
        Row(
            Modifier.align(Alignment.End).padding(end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Queued",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
            Text(
                " · ",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
            )
            Text(
                "Cancel",
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onCancel)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

// Tiny helpers kept inline; nothing else to see here.

@Composable
private fun AttachmentChips(
    attachments: List<StagedAttachment>,
    onRemove: (String) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        attachments.forEach { att ->
            AttachmentChip(att) { onRemove(att.uri) }
        }
    }
}

@Composable
private fun AttachmentChip(att: StagedAttachment, onRemove: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            (if (att.isImage) "🖼 " else "📎 ") + att.name,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        IconButton(onClick = onRemove, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Filled.Close, contentDescription = "Remove", modifier = Modifier.size(16.dp))
        }
    }
}
