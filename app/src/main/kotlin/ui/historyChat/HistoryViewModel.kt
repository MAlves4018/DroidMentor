package ui.historyChat

import androidx.lifecycle.ViewModel
import domain.model.Conversation
import domain.model.identity.ConversationId
import domain.model.identity.ProjectId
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

            val repositoryProjects = repository.projects

            val existingProjectIds = repositoryProjects
                .map { it.id.value }
                .toSet()

            val expandedIds = current.expandedProjectIds
                .intersect(existingProjectIds)

            val conversationsByProject = allSummaries
                .filter { it.projectId != null }
                .groupBy { it.projectId }

            val projectSummaries = repositoryProjects.map { project ->
                ProjectSummary(
                    id = project.id.value,
                    name = project.name,
                    conversations = conversationsByProject[
                        project.id.value
                    ].orEmpty(),
                    isExpanded = project.id.value in expandedIds
                )
            }

            val projectsById = projectSummaries.associateBy {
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
                groupConversations(
                    allSummaries.filter {
                        it.projectId == null
                    }
                )
            }

            _uiState.value = current.copy(
                groups = groups,
                projects = projectSummaries,
                expandedProjectIds = expandedIds,
                isLoading = false,
                errorMessage = null,

                pendingDeletion = current.pendingDeletion?.let {
                    summariesById[it.id]
                },

                pendingRename = current.pendingRename?.takeIf {
                    it.conversationId in summariesById
                },

                pendingProjectName =
                    current.pendingProjectName?.takeIf {
                        it.projectId == null ||
                                it.projectId in existingProjectIds
                    },

                pendingProjectDeletion =
                    current.pendingProjectDeletion?.let {
                        projectsById[it.id]
                    },

                pendingMoveConversation =
                    current.pendingMoveConversation?.let {
                        summariesById[it.id]
                    }
            )

        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _uiState.value = _uiState.value.copy(
                groups = emptyList(),
                projects = emptyList(),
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
            isPinned = metadata.isPinned,
            projectId = metadata.projectId?.value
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
        return try {
            when (action) {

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
                        errorMessage = null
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
                        errorMessage = null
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

                // Project creation

                ChatHistoryAction.RequestCreateProject -> {
                    _uiState.value = _uiState.value.copy(
                        pendingProjectName = ProjectNameState(),
                        errorMessage = null
                    )

                    null
                }

                // Project rename

                is ChatHistoryAction.RequestRenameProject -> {
                    val project = repository.findProject(
                        ProjectId(action.projectId)
                    )

                    _uiState.value = _uiState.value.copy(
                        pendingProjectName = project?.let {
                            ProjectNameState(
                                projectId = it.id.value,
                                name = it.name
                            )
                        },
                        errorMessage = null
                    )

                    null
                }

                is ChatHistoryAction.ProjectNameChanged -> {
                    val pending =
                        _uiState.value.pendingProjectName
                            ?: return null

                    _uiState.value = _uiState.value.copy(
                        pendingProjectName = pending.copy(
                            name = action.name
                        )
                    )

                    null
                }

                ChatHistoryAction.CancelProjectName -> {
                    _uiState.value = _uiState.value.copy(
                        pendingProjectName = null
                    )

                    null
                }

                ChatHistoryAction.ConfirmProjectName -> {
                    val pending =
                        _uiState.value.pendingProjectName
                            ?: return null

                    if (!pending.canConfirm) {
                        return null
                    }

                    val name = pending.name.trim()
                    val projectId = pending.projectId

                    if (projectId == null) {
                        val project = repository.createProject(name)

                        _uiState.value = _uiState.value.copy(
                            expandedProjectIds =
                                _uiState.value.expandedProjectIds +
                                        project.id.value,
                            searchQuery = ""
                        )

                    } else {
                        val id = ProjectId(projectId)

                        if (repository.findProject(id) != null) {
                            repository.renameProject(
                                id,
                                name
                            )
                        }
                    }

                    _uiState.value = _uiState.value.copy(
                        pendingProjectName = null
                    )

                    refresh()

                    null
                }

                // Project deletion

                is ChatHistoryAction.RequestDeleteProject -> {
                    val project = _uiState.value.projects
                        .firstOrNull {
                            it.id == action.projectId
                        }

                    _uiState.value = _uiState.value.copy(
                        pendingProjectDeletion = project,
                        errorMessage = null
                    )

                    null
                }

                ChatHistoryAction.CancelDeleteProject -> {
                    _uiState.value = _uiState.value.copy(
                        pendingProjectDeletion = null
                    )

                    null
                }

                ChatHistoryAction.ConfirmDeleteProject -> {
                    val pending =
                        _uiState.value.pendingProjectDeletion
                            ?: return null

                    val id = ProjectId(pending.id)

                    if (repository.findProject(id) != null) {
                        repository.deleteProject(id)
                    }

                    _uiState.value = _uiState.value.copy(
                        pendingProjectDeletion = null,
                        expandedProjectIds =
                            _uiState.value.expandedProjectIds -
                                    pending.id
                    )

                    refresh()

                    null
                }

                // Project expansion

                is ChatHistoryAction.ToggleProjectExpanded -> {
                    val id = action.projectId

                    if (repository.findProject(ProjectId(id)) == null) {
                        refresh()
                        return null
                    }

                    val expanded =
                        _uiState.value.expandedProjectIds

                    val updated = if (id in expanded) {
                        expanded - id
                    } else {
                        expanded + id
                    }

                    _uiState.value = _uiState.value.copy(
                        expandedProjectIds = updated
                    )

                    refresh()

                    null
                }

                // Create conversation inside a project

                is ChatHistoryAction.NewConversationInProject -> {
                    val id = ProjectId(action.projectId)

                    if (repository.findProject(id) == null) {
                        refresh()
                        return null
                    }

                    _uiState.value = _uiState.value.copy(
                        expandedProjectIds =
                            _uiState.value.expandedProjectIds +
                                    id.value,
                        searchQuery = ""
                    )

                    refresh()

                    HistoryEffect.Navigate(
                        NavigationAction.NewChatInProject(id)
                    )
                }

                // Conversation movement

                is ChatHistoryAction.RequestMoveConversation -> {
                    val summary = findSummary(
                        action.conversationId
                    )

                    _uiState.value = _uiState.value.copy(
                        pendingMoveConversation = summary,
                        errorMessage = null
                    )

                    null
                }

                ChatHistoryAction.CancelMoveConversation -> {
                    _uiState.value = _uiState.value.copy(
                        pendingMoveConversation = null
                    )

                    null
                }

                is ChatHistoryAction.ConfirmMoveConversation -> {
                    val pending =
                        _uiState.value.pendingMoveConversation
                            ?: return null

                    val conversationId = ConversationId(
                        pending.id
                    )

                    val projectId =
                        action.projectId?.let(::ProjectId)

                    if (repository.find(conversationId) == null) {
                        _uiState.value = _uiState.value.copy(
                            pendingMoveConversation = null
                        )

                        refresh()

                        return null
                    }

                    if (projectId != null) {
                        requireNotNull(
                            repository.findProject(projectId)
                        ) {
                            "Unknown project"
                        }
                    }

                    repository.moveToProject(
                        conversationId,
                        projectId
                    )

                    val expanded =
                        _uiState.value.expandedProjectIds

                    _uiState.value = _uiState.value.copy(
                        pendingMoveConversation = null,

                        expandedProjectIds =
                            if (projectId != null) {
                                expanded + projectId.value
                            } else {
                                expanded
                            }
                    )

                    refresh()

                    null
                }
            }

        } catch (e: CancellationException) {
            throw e

        } catch (_: Exception) {
            _uiState.value = _uiState.value.copy(
                errorMessage = errorFor(action)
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

            ChatHistoryAction.RequestCreateProject,
            ChatHistoryAction.ConfirmProjectName,
            is ChatHistoryAction.RequestRenameProject,
            is ChatHistoryAction.ProjectNameChanged ->
                "Unable to save project."

            is ChatHistoryAction.RequestDeleteProject,
            ChatHistoryAction.ConfirmDeleteProject ->
                "Unable to delete project."

            is ChatHistoryAction.RequestMoveConversation,
            is ChatHistoryAction.ConfirmMoveConversation ->
                "Unable to move conversation."

            is ChatHistoryAction.NewConversationInProject ->
                "Unable to create conversation in project."

            else ->
                "Unable to update History."
        }
}