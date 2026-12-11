package data.local.room

import androidx.room.withTransaction
import domain.branching.BranchGraph
import domain.model.Conversation
import domain.model.ConversationMetadata
import domain.model.Project
import domain.model.identity.ConversationId
import domain.model.identity.MessageId
import domain.model.identity.ProjectId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

internal class RoomConversationStore(
    private val database: DroidMentorDatabase
) {
    private val dao = database.conversationDao()
    private val projectDao = database.projectDao()
    private val branches = RoomBranchStore(database)

    data class Snapshot(
        val conversations: List<Conversation>,
        val active: ConversationId?,
        val nextSequences: Map<ConversationId, Long>,
        val metadata: Map<ConversationId, ConversationMetadata>,
        val projects: List<Project>
    )

    private suspend fun <T> transaction(
        block: suspend () -> T
    ): T =
        withContext(Dispatchers.IO) {
            database.withTransaction {
                block()
            }
        }

    private fun project(
        entity: ConversationEntity,
        graph: BranchGraph
    ): Conversation =
        Conversation(
            ConversationId(entity.id),
            graph.path(ConversationId(entity.id)),
            entity.branchTitle
        )

    suspend fun load(): Snapshot = transaction {
        val entities = dao.findAllIncludingDeleted()
        val graph = branches.load(entities)

        val visible = entities
            .filterNot { it.isDeleted }
            .sortedWith(
                compareByDescending<ConversationEntity> {
                    it.updatedAtMillis
                }.thenBy {
                    it.id
                }
            )

        Snapshot(
            conversations = visible.map {
                project(it, graph)
            },

            active = visible
                .firstOrNull { it.isActive }
                ?.id
                ?.let(::ConversationId),

            nextSequences = visible.associate {
                val id = ConversationId(it.id)
                id to graph.nextSequence(id)
            },

            metadata = visible.associate {
                ConversationId(it.id) to it.toMetadata()
            },

            projects = projectDao.findAll().map {
                it.toDomain()
            }
        )
    }

    // Project organization

    suspend fun createProject(name: String): Project = transaction {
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

        projectDao.insert(project.toEntity())

        project
    }

    suspend fun renameProject(
        id: ProjectId,
        name: String
    ): Unit = transaction {
        val normalizedName = name.trim()

        require(normalizedName.isNotBlank()) {
            "Project name cannot be blank"
        }

        check(
            projectDao.rename(
                id = id.value,
                name = normalizedName,
                timestamp = System.currentTimeMillis()
            ) == 1
        ) {
            "Unknown project"
        }
    }

    suspend fun deleteProject(
        id: ProjectId
    ): Unit = transaction {
        check(projectDao.deleteById(id.value) == 1) {
            "Unknown project"
        }
    }

    suspend fun moveToProject(
        conversationId: ConversationId,
        projectId: ProjectId?
    ): Unit = transaction {
        val entity = requireNotNull(
            dao.findById(conversationId.value)
        ) {
            "Unknown conversation"
        }

        if (projectId != null) {
            requireNotNull(
                projectDao.findById(projectId.value)
            ) {
                "Unknown project"
            }
        }

        val previousProjectId = entity.projectId
        val newProjectId = projectId?.value

        if (previousProjectId == newProjectId) {
            return@transaction
        }

        check(
            dao.moveToProject(
                id = conversationId.value,
                projectId = newProjectId
            ) == 1
        )

        val now = System.currentTimeMillis()

        touchProject(previousProjectId, now)
        touchProject(newProjectId, now)
    }

    private suspend fun touchProject(
        projectId: String?,
        timestamp: Long
    ) {
        if (projectId != null) {
            check(
                projectDao.updateTimestamp(
                    id = projectId,
                    timestamp = timestamp
                ) == 1
            ) {
                "Unknown project"
            }
        }
    }

    // Conversation creation

    suspend fun create(): Conversation = transaction {
        createConversation(projectId = null)
    }

    suspend fun createInProject(
        projectId: ProjectId
    ): Conversation = transaction {
        requireNotNull(
            projectDao.findById(projectId.value)
        ) {
            "Unknown project"
        }

        createConversation(projectId)
    }

    private suspend fun createConversation(
        projectId: ProjectId?
    ): Conversation {
        val conversation = Conversation(
            ConversationId(UUID.randomUUID().toString())
        )

        val now = System.currentTimeMillis()

        dao.clearActive()

        dao.upsert(
            conversation.toEntity(
                createdAtMillis = now,
                updatedAtMillis = now,
                isActive = true
            ).copy(
                projectId = projectId?.value
            )
        )

        touchProject(projectId?.value, now)

        return conversation
    }

    // History organization

    suspend fun rename(
        id: ConversationId,
        title: String
    ): Unit = transaction {
        val normalizedTitle = title.trim()

        require(normalizedTitle.isNotBlank()) {
            "Conversation title cannot be blank"
        }

        check(
            dao.rename(
                id = id.value,
                title = normalizedTitle
            ) == 1
        ) {
            "Unknown conversation"
        }
    }

    suspend fun setPinned(
        id: ConversationId,
        isPinned: Boolean
    ): Unit = transaction {
        check(
            dao.setPinned(
                id = id.value,
                isPinned = isPinned
            ) == 1
        ) {
            "Unknown conversation"
        }
    }

    // Conversation management

    suspend fun activate(
        id: ConversationId
    ): Boolean = transaction {
        if (dao.findById(id.value) == null) {
            false
        } else {
            dao.clearActive()

            check(dao.setActive(id.value) == 1)

            true
        }
    }

    suspend fun change(
        id: ConversationId,
        operation: (BranchGraph) -> BranchGraph
    ): Conversation = transaction {
        val entity = dao.findById(id.value)
            ?: error("Unknown conversation")

        val old = branches.load(
            dao.findAllIncludingDeleted()
        )

        val next = operation(old)

        branches.commit(old, next)

        dao.upsert(
            entity.copy(
                activeHeadId = next.heads.getValue(id)?.value,
                updatedAtMillis = System.currentTimeMillis()
            )
        )

        project(entity, next)
    }

    // Conversation branching

    suspend fun fork(
        expected: Conversation,
        target: MessageId
    ): Conversation = transaction {
        val source = requireNotNull(
            dao.findById(expected.id.value)
        )

        val old = branches.load(
            dao.findAllIncludingDeleted()
        )

        check(project(source, old) == expected) {
            "Conversation changed"
        }

        val id = ConversationId(
            UUID.randomUUID().toString()
        )

        val next = old.fork(
            expected.id,
            target,
            id
        )

        val now = System.currentTimeMillis()

        val baseTitle = "Branch ${expected.title}"

        val titles = dao.findAllIncludingDeleted()
            .filterNot { it.isDeleted }
            .mapNotNull { it.branchTitle }
            .toSet()

        val title = generateSequence(1) { it + 1 }
            .map {
                if (it == 1) baseTitle
                else "$baseTitle ($it)"
            }
            .first { it !in titles }

        val branch = Conversation(
            id,
            next.path(id),
            title
        )

        // Inherit project membership without switching
        // the currently active conversation.
        dao.upsert(
            branch.toEntity(
                createdAtMillis = now,
                updatedAtMillis = now,
                isActive = false
            ).copy(
                projectId = source.projectId
            )
        )

        touchProject(source.projectId, now)

        branch
    }

    suspend fun delete(
        id: ConversationId
    ): Unit = transaction {
        val entity = dao.findById(id.value)
            ?: return@transaction

        val old = branches.load(
            dao.findAllIncludingDeleted()
        )

        dao.upsert(
            entity.copy(
                isDeleted = true,
                isActive = false,
                activeHeadId = null,
                branchTitle = null,
                projectId = null
            )
        )

        branches.commit(
            old,
            old.delete(id)
        )

        touchProject(
            entity.projectId,
            System.currentTimeMillis()
        )
    }

    suspend fun leaveActive(): Unit = transaction {
        dao.clearActive()
    }
}