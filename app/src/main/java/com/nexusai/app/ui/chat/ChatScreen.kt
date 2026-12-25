package com.nexusai.app.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexusai.app.data.ChatRole
import com.nexusai.app.ui.components.ErrorNote
import com.nexusai.app.ui.components.IconBtn
import com.nexusai.app.ui.components.MonoLabel
import com.nexusai.app.ui.components.NexusIcons
import com.nexusai.app.ui.components.PrimaryButton
import com.nexusai.app.ui.components.TopBar
import com.nexusai.app.ui.components.Wordmark
import com.nexusai.app.ui.theme.nexusColors

@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    onOpenModels: () -> Unit,
    onNewChat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val c = nexusColors
    val listState = rememberLazyListState()

    val itemCount = state.messages.size + if (state.streamingReply != null) 1 else 0
    LaunchedEffect(itemCount, state.streamingReply?.length) {
        if (itemCount > 0) {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val nearBottom = itemCount - 1 - lastVisible <= 1
            if (nearBottom || state.isStreaming) {
                listState.scrollToItem(itemCount - 1)
                listState.scrollBy(100_000f)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(c.background)
            .statusBarsPadding(),
    ) {
        TopBar(
            title = state.title,
            chip = state.modelLabel.ifBlank { null },
            actions = {
                IconBtn(NexusIcons.Chat, "New chat", onNewChat)
            },
        )

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (state.messages.isEmpty() && state.streamingReply == null && !state.isLoading) {
                ChatEmptyState(state = state, onPickSample = viewModel::sendSample, onOpenModels = onOpenModels)
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    items(state.messages, key = { it.id }) { message ->
                        if (message.role == ChatRole.USER) {
                            UserBubble(message.content)
                        } else {
                            AssistantMessage(message.content, streaming = false)
                        }
                    }
                    state.streamingReply?.let { text ->
                        item(key = "streaming-reply") {
                            AssistantMessage(content = text, streaming = true)
                        }
                    }
                }
            }
        }

        state.error?.let { error ->
            ErrorNote(
                message = error,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                onDismiss = viewModel::clearError,
            )
        }

        Composer(
            value = state.input,
            onValueChange = viewModel::onInputChange,
            isStreaming = state.isStreaming,
            onSend = viewModel::send,
            onStop = viewModel::stop,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 10.dp),
        )
    }
}

@Composable
private fun ChatEmptyState(
    state: ChatUiState,
    onPickSample: (String) -> Unit,
    onOpenModels: () -> Unit,
) {
    val c = nexusColors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
    ) {
        Wordmark(fontSize = 24.sp)
        Spacer(Modifier.height(18.dp))
        Text("Ask anything.", style = MaterialTheme.typography.displayMedium, color = c.ink)
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (state.isLocalProvider) {
                "Replies come from a model running on this phone. Nothing leaves the device."
            } else {
                "Replies come from ${state.modelLabel.ifBlank { "your provider" }}. Chats are saved on this phone."
            },
            style = MaterialTheme.typography.bodyLarge,
            color = c.muted,
        )
        Spacer(Modifier.height(26.dp))
        MonoLabel("TRY A PROMPT")
        Spacer(Modifier.height(10.dp))
        SamplePromptChips(ChatViewModel.SAMPLE_PROMPTS, onPickSample)

        if (state.isLocalProvider && !state.hasActiveLocalModel) {
            Spacer(Modifier.height(26.dp))
            Surface(shape = RoundedCornerShape(20.dp), color = c.surface) {
                Column(Modifier.fillMaxWidth().padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(NexusIcons.Lock, contentDescription = null, tint = c.ink, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("No on-device model yet", style = MaterialTheme.typography.titleMedium, color = c.ink)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Download a small model once, then chat offline.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.muted,
                    )
                    Spacer(Modifier.height(14.dp))
                    PrimaryButton(
                        text = "Choose a model",
                        onClick = onOpenModels,
                        modifier = Modifier.fillMaxWidth(),
                        icon = NexusIcons.Models,
                    )
                }
            }
        }
    }
}
