package com.nexusai.app.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexusai.app.data.ChatRepository
import com.nexusai.app.data.db.ChatSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HistoryUiState(
    val chats: List<ChatSummary> = emptyList(),
    val renameTarget: ChatSummary? = null,
    val deleteTarget: ChatSummary? = null,
    val isLoading: Boolean = true,
)

private data class Dialogs(val rename: ChatSummary? = null, val delete: ChatSummary? = null)

class HistoryViewModel(
    private val repository: ChatRepository,
) : ViewModel() {

    private val chats = repository.observeChats()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val dialogs = MutableStateFlow(Dialogs())

    val state: StateFlow<HistoryUiState> = combine(chats, dialogs) { list, dialog ->
        HistoryUiState(
            chats = list.orEmpty(),
            renameTarget = dialog.rename,
            deleteTarget = dialog.delete,
            isLoading = list == null,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, HistoryUiState())

    fun requestRename(chat: ChatSummary) {
        dialogs.update { it.copy(rename = chat) }
    }

    fun dismissRename() {
        dialogs.update { it.copy(rename = null) }
    }

    fun confirmRename(title: String) {
        val target = dialogs.value.rename ?: return
        if (title.isBlank()) return
        dialogs.update { it.copy(rename = null) }
        viewModelScope.launch { repository.renameChat(target.id, title) }
    }

    fun requestDelete(chat: ChatSummary) {
        dialogs.update { it.copy(delete = chat) }
    }

    fun dismissDelete() {
        dialogs.update { it.copy(delete = null) }
    }

    fun confirmDelete() {
        val target = dialogs.value.delete ?: return
        dialogs.update { it.copy(delete = null) }
        viewModelScope.launch { repository.deleteChat(target.id) }
    }
}
