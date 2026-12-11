package ui.historyChat

import androidx.lifecycle.ViewModel
import domain.model.Conversation
import domain.model.identity.ConversationId
import domain.repository.ConversationRepository
import domain.usecase.SearchConversationsUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import ui.historyChat.components.ConversationGroup
import ui.navigation.NavigationAction
import java.util.Calendar

class HistoryViewModel(
    private val repository: ConversationRepository
) : ViewModel() {

    private val searchConversations =
        SearchConversationsUseCase(repository)

    private val _uiState =
        MutableStateFlow(HistoryUiState())

    val uiState: StateFlow<HistoryUiState> =
        _uiState.asStateFlow()

    init {
        refresh()
    }

    // Presentation state

    fun refresh() {
        try {
            val current = _uiState.value

            val allSummaries = searchConversations("")
                .map(::toSummary)

            val summariesById = allSummaries.associateBy {
                it.id
            }

            val groups = if (current.isSearching) {
                val results = searchConversations(
                    current.searchQuery
                ).map(::toSummary)

                listOf(
                    ConversationGroup(
                        title = "Search results",
                        conversations = results
                    )
                )
            } else {
                groupConversations(allSummaries)
            }

            _uiState.value = current.copy(
                groups = groups,
                isLoading = false,
                errorMessage = null,

                pendingDeletion = current.pendingDeletion?.let {
                    summariesById[it.id]
                },

                pendingRename = current.pendingRename?.takeIf {
                    it.conversationId in summariesById
                }
            )

        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _uiState.value = _uiState.value.copy(
                groups = emptyList(),
                isLoading = false,
                errorMessage = "Unable to load conversations."
            )
        }
    }

    private fun toSummary(
        conversation: Conversation
    ): ConversationSummary {
        val metadata = requireNotNull(
            repository.findMetadata(conversation.id)
        ) {
            "Missing conversation metadata"
        }

        return ConversationSummary(
            id = conversation.id.value,
            title = metadata.displayTitle(conversation),

            lastActivity = if (
                repository.activeId == conversation.id
            ) {
                "Active"
            } else {
                "Saved"
            },

            lastActivityAt = metadata.lastActivityAt,
            isPinned = metadata.isPinned
        )
    }

    private fun findSummary(
        conversationId: String
    ): ConversationSummary? =
        repository.find(
            ConversationId(conversationId)
        )?.let(::toSummary)

    // Date-based History organization

    private fun groupConversations(
        conversations: List<ConversationSummary>
    ): List<ConversationGroup> {

        if (conversations.isEmpty()) {
            return listOf(
                ConversationGroup(
                    title = "Conversations",
                    conversations = emptyList()
                )
            )
        }

        val today = startOfDay(0)
        val yesterday = startOfDay(-1)
        val previousWeek = startOfDay(-7)
        val previousMonth = startOfDay(-30)

        return conversations.groupBy { conversation ->
            when {
                conversation.isPinned ->
                    "Pinned"

                conversation.lastActivityAt >= today ->
                    "Today"

                conversation.lastActivityAt >= yesterday ->
                    "Yesterday"

                conversation.lastActivityAt >= previousWeek ->
                    "Previous 7 days"

                conversation.lastActivityAt >= previousMonth ->
                    "Previous 30 days"

                else ->
                    "Older"
            }
        }.map { (title, items) ->
            ConversationGroup(
                title = title,
                conversations = items
            )
        }
    }

    private fun startOfDay(
        daysOffset: Int
    ): Long =
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)

            add(Calendar.DAY_OF_YEAR, daysOffset)
        }.timeInMillis

    // UI actions

    suspend fun onAction(
        action: ChatHistoryAction
    ): HistoryEffect? {
        // A confirmation without a pending operation is a no-op, including for feedback.
        if (action == ChatHistoryAction.ConfirmDeleteConversation && _uiState.value.pendingDeletion == null) return null
        if (action == ChatHistoryAction.ConfirmRename && _uiState.value.pendingRename == null) return null
        _uiState.value = _uiState.value.copy(operationError = null)
        return try {
            when (action) {
                ChatHistoryAction.DismissOperationError -> null

                // Navigation

                ChatHistoryAction.NewConversation ->
                    HistoryEffect.Navigate(
                        NavigationAction.NewChat
                    )

                ChatHistoryAction.OpenSettings ->
                    HistoryEffect.Navigate(
                        NavigationAction.OpenSettings
                    )

                ChatHistoryAction.OpenAbout ->
                    HistoryEffect.Navigate(
                        NavigationAction.OpenAbout
                    )

                ChatHistoryAction.OpenTitle ->
                    HistoryEffect.Navigate(
                        NavigationAction.OpenTitle
                    )

                is ChatHistoryAction.OpenConversation -> {
                    val id = ConversationId(
                        action.conversationId
                    )

                    if (repository.find(id) != null) {
                        HistoryEffect.Navigate(
                            NavigationAction.OpenConversation(id)
                        )
                    } else {
                        refresh()
                        null
                    }
                }

                // History search

                is ChatHistoryAction.SearchQueryChanged -> {
                    _uiState.value = _uiState.value.copy(
                        searchQuery = action.query
                    )

                    refresh()

                    null
                }

                ChatHistoryAction.ClearSearch -> {
                    _uiState.value = _uiState.value.copy(
                        searchQuery = ""
                    )

                    refresh()

                    null
                }

                // Conversation deletion

                is ChatHistoryAction.RequestDeleteConversation -> {
                    _uiState.value = _uiState.value.copy(
                        pendingDeletion = null,
                        operationError = null
                    )

                    val summary = findSummary(
                        action.conversationId
                    )

                    _uiState.value = _uiState.value.copy(
                        pendingDeletion = summary
                    )

                    if (summary == null) {
                        refresh()
                    }

                    null
                }

                ChatHistoryAction.CancelDeleteConversation -> {
                    _uiState.value = _uiState.value.copy(
                        pendingDeletion = null
                    )

                    null
                }

                ChatHistoryAction.ConfirmDeleteConversation -> {
                    val pending =
                        _uiState.value.pendingDeletion
                            ?: return null

                    val id = ConversationId(pending.id)

                    if (repository.find(id) == null) {
                        _uiState.value = _uiState.value.copy(
                            pendingDeletion = null
                        )

                        refresh()

                        null
                    } else {
                        repository.delete(id)

                        _uiState.value = _uiState.value.copy(
                            pendingDeletion = null
                        )

                        refresh()

                        HistoryEffect.ConversationDeleted(id)
                    }
                }

                // Conversation rename

                is ChatHistoryAction.RequestRenameConversation -> {
                    val summary = findSummary(
                        action.conversationId
                    )

                    _uiState.value = _uiState.value.copy(
                        pendingRename = summary?.let {
                            ConversationRenameState(
                                conversationId = it.id,
                                title = it.title
                            )
                        },
                        operationError = null
                    )

                    null
                }

                is ChatHistoryAction.RenameTitleChanged -> {
                    val pending =
                        _uiState.value.pendingRename
                            ?: return null

                    _uiState.value = _uiState.value.copy(
                        pendingRename = pending.copy(
                            title = action.title
                        )
                    )

                    null
                }

                ChatHistoryAction.CancelRename -> {
                    _uiState.value = _uiState.value.copy(
                        pendingRename = null
                    )

                    null
                }

                ChatHistoryAction.ConfirmRename -> {
                    val pending =
                        _uiState.value.pendingRename
                            ?: return null

                    if (!pending.canConfirm) {
                        return null
                    }

                    val id = ConversationId(
                        pending.conversationId
                    )

                    if (repository.find(id) != null) {
                        repository.rename(
                            id,
                            pending.title.trim()
                        )
                    }

                    _uiState.value = _uiState.value.copy(
                        pendingRename = null
                    )

                    refresh()

                    null
                }

                // Conversation pinning

                is ChatHistoryAction.SetConversationPinned -> {
                    val id = ConversationId(
                        action.conversationId
                    )

                    if (repository.find(id) != null) {
                        repository.setPinned(
                            id,
                            action.isPinned
                        )
                    }

                    refresh()

                    null
                }

            }

        } catch (e: CancellationException) {
            throw e

        } catch (_: Exception) {
            _uiState.value = _uiState.value.copy(
                operationError = errorFor(action)
            )

            null
        }
    }

    private fun errorFor(
        action: ChatHistoryAction
    ): String =
        when (action) {
            is ChatHistoryAction.OpenConversation ->
                "Unable to open conversation."

            is ChatHistoryAction.RequestDeleteConversation,
            ChatHistoryAction.ConfirmDeleteConversation ->
                "Unable to delete conversation."

            is ChatHistoryAction.RequestRenameConversation,
            is ChatHistoryAction.RenameTitleChanged,
            ChatHistoryAction.ConfirmRename ->
                "Unable to rename conversation."

            is ChatHistoryAction.SetConversationPinned ->
                "Unable to update pin status."

            else ->
                "Unable to update History."
        }
}
