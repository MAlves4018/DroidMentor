package ui.historyChat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import domain.model.identity.ConversationId
import domain.repository.ConversationRepository
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import ui.navigation.NavigationAction

/**
 * Connects the History ViewModel, repository and navigation.
 */
@Composable
fun HistoryNavigation(
    onNavigate: (NavigationAction) -> Unit,
    repository: ConversationRepository,
    onConversationDeleted: (ConversationId) -> Unit = {},
) {
    val model: HistoryViewModel = viewModel(
        key = "droidmentor-history",
        factory = HistoryViewModelFactory(repository),
    )

    val state by model.uiState.collectAsStateWithLifecycle()

    // Observe conversation, metadata and project changes.

    LaunchedEffect(repository, model) {
        snapshotFlow {
            Triple(
                repository.conversations.toList(),
                repository.activeId,
                repository.conversationMetadata.toMap()
            ) to repository.projects.toList()
        }.collect {
            model.refresh()
        }
    }

    val scope = rememberCoroutineScope()

    val dispatch: (ChatHistoryAction) -> Unit = { action ->
        scope.launch {
            when (val effect = model.onAction(action)) {

                is HistoryEffect.Navigate ->
                    onNavigate(effect.action)

                is HistoryEffect.ConversationDeleted ->
                    onConversationDeleted(effect.id)

                null -> Unit
            }
        }
    }

    ChatHistoryScreen(
        groups = state.groups,
        isLoading = state.isLoading,
        errorMessage = state.errorMessage,
        pendingDeletion = state.pendingDeletion,

        onAction = dispatch,

        onSettings = {
            dispatch(ChatHistoryAction.OpenSettings)
        },

        onAbout = {
            dispatch(ChatHistoryAction.OpenAbout)
        },

        onTitleClick = {
            dispatch(ChatHistoryAction.OpenTitle)
        },

        // History organization

        showSearch = true,
        searchQuery = state.searchQuery,
        hasNoSearchResults = state.hasNoSearchResults,
        pendingRename = state.pendingRename,

        // Project organization

        projects = state.projects,
        pendingProjectName = state.pendingProjectName,
        pendingProjectDeletion = state.pendingProjectDeletion,
        pendingMoveConversation = state.pendingMoveConversation
    )
}