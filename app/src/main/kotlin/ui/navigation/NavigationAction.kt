package ui.navigation

import domain.model.identity.ConversationId
import domain.model.identity.ProjectId

sealed interface NavigationAction {

    data object NewChat : NavigationAction

    data class NewChatInProject(
        val projectId: ProjectId
    ) : NavigationAction

    data object OpenTitle : NavigationAction

    data object OpenHistory : NavigationAction

    data class OpenConversation(
        val conversationId: ConversationId,
        val fromConversationId: ConversationId? = null,
    ) : NavigationAction

    data object OpenSettings : NavigationAction

    data object OpenAbout : NavigationAction

    data object Back : NavigationAction
}