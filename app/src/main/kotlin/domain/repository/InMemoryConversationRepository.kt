package domain.repository

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import domain.model.Conversation
import domain.model.ConversationMetadata
import domain.model.Project
import domain.model.identity.ConversationId
import domain.model.identity.ProjectId
import java.util.UUID

class InMemoryConversationRepository : ConversationRepository {

    private val items = mutableStateListOf<Conversation>()

    private val selection =
        mutableStateOf<ConversationId?>(null)

    private val metadata =
        mutableStateMapOf<ConversationId, ConversationMetadata>()

    private val projectItems =
        mutableStateMapOf<ProjectId, Project>()

    override val conversations: List<Conversation>
        get() = items

    override val activeId: ConversationId?
        get() = selection.value

    override val conversationMetadata: Map<ConversationId, ConversationMetadata>
        get() = metadata

    override val projects: List<Project>
        get() = projectItems.values.sortedWith(
            compareByDescending<Project> {
                it.updatedAtMillis
            }.thenBy {
                it.id.value
            }
        )

    override suspend fun initialize() = Unit

    override fun find(id: ConversationId): Conversation? =
        items.firstOrNull { it.id == id }

    // Project organization

    override suspend fun createProject(name: String): Project {
        val normalizedName = name.trim()

        require(normalizedName.isNotBlank()) {
            "Project name cannot be blank"
        }

        val now = System.currentTimeMillis()

        val project = Project(
            id = ProjectId(UUID.randomUUID().toString()),
            name = normalizedName,
            createdAtMillis = now,
            updatedAtMillis = now
        )

        projectItems[project.id] = project

        return project
    }

    override suspend fun renameProject(
        id: ProjectId,
        name: String
    ) {
        val normalizedName = name.trim()

        require(normalizedName.isNotBlank()) {
            "Project name cannot be blank"
        }

        val project = checkNotNull(projectItems[id]) {
            "Unknown project"
        }

        projectItems[id] = project.copy(
            name = normalizedName,
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    override suspend fun deleteProject(id: ProjectId) {
        check(projectItems.containsKey(id)) {
            "Unknown project"
        }

        metadata.values
            .filter { it.projectId == id }
            .forEach { current ->
                metadata[current.conversationId] = current.copy(
                    projectId = null
                )
            }

        projectItems.remove(id)
    }

    override suspend fun moveToProject(
        conversationId: ConversationId,
        projectId: ProjectId?
    ) {
        val current = requireNotNull(metadata[conversationId]) {
            "Unknown conversation"
        }

        if (projectId != null) {
            require(projectItems.containsKey(projectId)) {
                "Unknown project"
            }
        }

        val previousProjectId = current.projectId

        if (previousProjectId == projectId) return

        metadata[conversationId] = current.copy(
            projectId = projectId
        )

        val now = System.currentTimeMillis()

        touchProject(previousProjectId, now)
        touchProject(projectId, now)
    }

    private fun touchProject(
        projectId: ProjectId?,
        timestamp: Long
    ) {
        if (projectId == null) return

        val project = checkNotNull(projectItems[projectId]) {
            "Unknown project"
        }

        projectItems[projectId] = project.copy(
            updatedAtMillis = timestamp
        )
    }

    // Conversation creation

    override suspend fun create(): Conversation =
        createConversation(projectId = null)

    override suspend fun createInProject(
        projectId: ProjectId
    ): Conversation {
        require(projectItems.containsKey(projectId)) {
            "Unknown project"
        }

        return createConversation(projectId)
    }

    private fun createConversation(
        projectId: ProjectId?
    ): Conversation {
        val conversation = Conversation(
            ConversationId(UUID.randomUUID().toString())
        )

        val now = System.currentTimeMillis()

        items.add(0, conversation)

        metadata[conversation.id] = ConversationMetadata(
            conversationId = conversation.id,
            lastActivityAt = now,
            projectId = projectId
        )

        selection.value = conversation.id

        touchProject(projectId, now)

        return conversation
    }

    // History organization

    override suspend fun rename(
        id: ConversationId,
        title: String
    ) {
        val normalizedTitle = title.trim()

        require(normalizedTitle.isNotBlank()) {
            "Conversation title cannot be blank"
        }

        val current = checkNotNull(metadata[id]) {
            "Unknown conversation"
        }

        metadata[id] = current.copy(
            customTitle = normalizedTitle
        )
    }

    override suspend fun setPinned(
        id: ConversationId,
        isPinned: Boolean
    ) {
        val current = checkNotNull(metadata[id]) {
            "Unknown conversation"
        }

        metadata[id] = current.copy(
            isPinned = isPinned
        )
    }

    // Conversation management

    override suspend fun activate(
        id: ConversationId
    ): Boolean {
        if (find(id) == null) return false

        selection.value = id

        return true
    }

    override suspend fun save(conversation: Conversation) {
        val index = items.indexOfFirst {
            it.id == conversation.id
        }

        require(index >= 0) {
            "Unknown conversation"
        }

        val current = checkNotNull(metadata[conversation.id]) {
            "Missing conversation metadata"
        }

        items.removeAt(index)
        items.add(0, conversation)

        metadata[conversation.id] = current.copy(
            lastActivityAt = System.currentTimeMillis()
        )
    }

    override suspend fun delete(id: ConversationId) {
        items.removeAll { it.id == id }

        val removedMetadata = metadata.remove(id)

        if (selection.value == id) {
            selection.value = null
        }

        touchProject(
            removedMetadata?.projectId,
            System.currentTimeMillis()
        )
    }

    override suspend fun leaveActive() {
        selection.value = null
    }

    override fun resumableId(): ConversationId? =
        activeId?.takeIf { find(it) != null }
}