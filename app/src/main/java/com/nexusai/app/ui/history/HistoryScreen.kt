package com.nexusai.app.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexusai.app.data.db.ChatSummary
import com.nexusai.app.domain.formatRelativeTime
import com.nexusai.app.ui.components.Hairline
import com.nexusai.app.ui.components.IconBtn
import com.nexusai.app.ui.components.MonoLabel
import com.nexusai.app.ui.components.NexusDialog
import com.nexusai.app.ui.components.NexusIcons
import com.nexusai.app.ui.components.NexusTextField
import com.nexusai.app.ui.components.PrimaryButton
import com.nexusai.app.ui.components.TopBar
import com.nexusai.app.ui.components.Wordmark
import com.nexusai.app.ui.theme.nexusColors
import androidx.compose.ui.unit.sp

@Composable
fun HistoryScreen(
    viewModel: HistoryViewModel,
    onOpenChat: (Long) -> Unit,
    onStartChat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val c = nexusColors
    val count = state.chats.size
    val chip = if (state.isLoading) null else "$count ${if (count == 1) "CHAT" else "CHATS"}"

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(c.background)
            .statusBarsPadding(),
    ) {
        TopBar(title = "History", chip = chip)

        if (!state.isLoading && state.chats.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(20.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.Start,
            ) {
                Wordmark(fontSize = 24.sp)
                Spacer(Modifier.height(18.dp))
                Text("No chats yet.", style = MaterialTheme.typography.displayMedium, color = c.ink)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Chats you start are saved here, on this phone.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = c.muted,
                )
                Spacer(Modifier.height(22.dp))
                PrimaryButton("Start a chat", onStartChat)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                items(state.chats, key = { it.id }) { chat ->
                    ChatRow(
                        chat = chat,
                        onOpen = { onOpenChat(chat.id) },
                        onRename = { viewModel.requestRename(chat) },
                        onDelete = { viewModel.requestDelete(chat) },
                    )
                    Hairline(Modifier.padding(horizontal = 20.dp))
                }
            }
        }
    }

    state.renameTarget?.let { target ->
        var title by remember(target.id) { mutableStateOf(target.title) }
        NexusDialog(
            title = "Rename chat",
            body = "Give this chat a name you will find again.",
            onDismiss = viewModel::dismissRename,
            confirmLabel = "Save",
            onConfirm = { viewModel.confirmRename(title) },
            confirmEnabled = title.isNotBlank(),
        ) {
            NexusTextField(value = title, onValueChange = { title = it }, placeholder = "Chat title")
        }
    }

    state.deleteTarget?.let { target ->
        val messages = if (target.messageCount == 1) "1 message" else "${target.messageCount} messages"
        NexusDialog(
            title = "Delete this chat?",
            body = "\"${target.title}\" and its $messages will be removed from this phone. This cannot be undone.",
            onDismiss = viewModel::dismissDelete,
            confirmLabel = "Delete",
            onConfirm = viewModel::confirmDelete,
            destructive = true,
        )
    }
}

@Composable
private fun ChatRow(
    chat: ChatSummary,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val c = nexusColors
    val time = remember(chat.updatedAt) { formatRelativeTime(chat.updatedAt) }
    val meta = "${time.uppercase()} · ${chat.messageCount} ${if (chat.messageCount == 1) "MESSAGE" else "MESSAGES"}"
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = chat.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = c.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(5.dp))
                MonoLabel(meta)
            }
            Spacer(Modifier.width(4.dp))
            IconBtn(NexusIcons.Edit, "Rename ${chat.title}", onRename, tint = c.muted, size = 38, iconSize = 18)
            IconBtn(NexusIcons.Trash, "Delete ${chat.title}", onDelete, tint = c.muted, size = 38, iconSize = 18)
        }
        if (!chat.lastMessage.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = chat.lastMessage.replace('\n', ' ').trim(),
                style = MaterialTheme.typography.bodyMedium,
                color = c.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 12.dp),
            )
        }
    }
}
