package data.local.room

import domain.branching.BranchNode
import domain.model.Conversation
import domain.model.ConversationMetadata
import domain.model.Message
import domain.model.Project
import domain.model.Role
import domain.model.identity.ConversationId
import domain.model.identity.MessageId
import domain.model.identity.ProjectId

// Room -> Domain

fun MessageEntity.toDomain(): Message =
    Message(
        id = MessageId(id),
        role = Role.valueOf(role),
        content = content,
        sequence = sequence
    )

internal fun MessageEntity.toBranchNode() =
    BranchNode(
        toDomain(),
        parentId?.let(::MessageId),
        ConversationId(conversationId)
    )

fun ConversationEntity.toMetadata(): ConversationMetadata =
    ConversationMetadata(
        conversationId = ConversationId(id),
        lastActivityAt = updatedAtMillis,
        customTitle = customTitle,
        isPinned = isPinned,
        projectId = projectId?.let(::ProjectId)
    )

fun ProjectEntity.toDomain(): Project =
    Project(
        id = ProjectId(id),
        name = name,
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis
    )

// Domain -> Room

fun Conversation.toEntity(
    createdAtMillis: Long,
    updatedAtMillis: Long,
    isActive: Boolean
): ConversationEntity =
    ConversationEntity(
        id = id.value,
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis,
        isActive = isActive,
        branchTitle = branchTitle,
        activeHeadId = messages.lastOrNull()?.id?.value
    )

fun Message.toEntity(
    conversationId: String,
    createdAtMillis: Long
): MessageEntity =
    MessageEntity(
        id = id.value,
        conversationId = conversationId,
        role = role.name,
        content = content,
        sequence = sequence,
        createdAtMillis = createdAtMillis
    )

fun Project.toEntity(): ProjectEntity =
    ProjectEntity(
        id = id.value,
        name = name,
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis
    )