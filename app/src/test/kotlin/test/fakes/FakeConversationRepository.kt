package test.fakes

import domain.model.Conversation
import domain.model.ConversationMetadata
import domain.model.Project
import domain.model.identity.ConversationId
import domain.model.identity.ProjectId
import domain.repository.ConversationRepository

/** Deterministic, dependency-free fake shared by presentation tests. */
class FakeConversationRepository(
    initialConversations: List<Conversation> = emptyList(),
    initialActiveId: ConversationId? = null,
) : ConversationRepository {

    private val entries = initialConversations.toMutableList()
    private var selection = initialActiveId

    private var nextId = 0
    private var nextProjectId = 0
    private var timestamp = initialConversations.size.toLong()

    private val metadata = initialConversations
        .mapIndexed { index, conversation ->
            conversation.id to ConversationMetadata(
                conversationId = conversation.id,
                lastActivityAt = (initialConversations.size - index).toLong()
            )
        }
        .toMap()
        .toMutableMap()

    private val projectItems = mutableMapOf<ProjectId, Project>()

    init {
        require(entries.map { it.id }.distinct().size == entries.size)
        require(initialActiveId == null || entries.any { it.id == initialActiveId })
    }

    val savedIds = mutableListOf<ConversationId>()
    val deletedIds = mutableListOf<ConversationId>()

    override val conversations: List<Conversation>
        get() = entries.toList()

    override val activeId: ConversationId?
        get() = selection

    override val conversationMetadata: Map<ConversationId, ConversationMetadata>
        get() = metadata.toMap()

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
        entries.firstOrNull { it.id == id }

    private fun nextTimestamp(): Long = ++timestamp

    // Project organization

    override suspend fun createProject(name: String): Project {
        val normalizedName = name.trim()

        require(normalizedName.isNotBlank()) {
            "Project name cannot be blank"
        }

        val now = nextTimestamp()

        val project = Project(
            id = ProjectId("fake-project-${++nextProjectId}"),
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
            updatedAtMillis = nextTimestamp()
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

        val now = nextTimestamp()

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
        val id = generateSequence {
            ConversationId("fake-conversation-${++nextId}")
        }.first { candidate ->
            find(candidate) == null
        }

        val conversation = Conversation(id)
        val now = nextTimestamp()

        entries.add(0, conversation)

        metadata[id] = ConversationMetadata(
            conversationId = id,
            lastActivityAt = now,
            projectId = projectId
        )

        selection = id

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

    override suspend fun activate(id: ConversationId): Boolean {
        if (find(id) == null) return false

        selection = id

        return true
    }

    override suspend fun save(conversation: Conversation) {
        val index = entries.indexOfFirst {
            it.id == conversation.id
        }

        require(index >= 0) {
            "Unknown conversation"
        }

        val current = checkNotNull(metadata[conversation.id]) {
            "Missing conversation metadata"
        }

        entries.removeAt(index)
        entries.add(0, conversation)

        metadata[conversation.id] = current.copy(
            lastActivityAt = nextTimestamp()
        )

        savedIds.add(conversation.id)
    }

    override suspend fun delete(id: ConversationId) {
        entries.removeAll { it.id == id }

        val removedMetadata = metadata.remove(id)

        if (selection == id) {
            selection = null
        }

        deletedIds.add(id)

        if (removedMetadata?.projectId != null) {
            touchProject(
                removedMetadata.projectId,
                nextTimestamp()
            )
        }
    }

    override suspend fun leaveActive() {
        selection = null
    }

    override fun resumableId(): ConversationId? =
        selection?.takeIf { find(it) != null }
}