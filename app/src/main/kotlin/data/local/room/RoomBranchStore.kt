package data.local.room

import domain.branching.BranchGraph
import domain.model.identity.ConversationId
import domain.model.identity.MessageId

/** Shared row persistence; every operation runs inside RoomConversationStore's transaction. */
internal class RoomBranchStore(database: DroidMentorDatabase) {
    private val messages = database.messageDao()
    private val conversations = database.conversationDao()

    suspend fun load(entities: List<ConversationEntity>): BranchGraph {
        val owners = entities.map { it.id }.toSet()
        val rows = messages.findAll()
        require(rows.all { it.conversationId in owners })
        return BranchGraph(rows.map { it.toBranchNode() }, entities.filterNot { it.isDeleted }
            .associate { ConversationId(it.id) to it.activeHeadId?.let(::MessageId) })
    }

    suspend fun commit(old: BranchGraph, next: BranchGraph) {
        val before = old.nodes.associateBy { it.message.id }
        val after = next.nodes.associateBy { it.message.id }
        val persisted = messages.findAll().associateBy { it.id }
        val now = System.currentTimeMillis()
        // Delete moved rows before inserting, preserving the existing unique owner/sequence index.
        old.nodes.filter { after[it.message.id]?.message?.sequence != it.message.sequence }
            .groupBy { it.owner }.forEach { (owner, rows) ->
                rows.map { it.message.id.value }.chunked(998).forEach { messages.deleteIds(owner.value, it) }
            }
        val changed = next.nodes.filter { before[it.message.id] != it }
        if (changed.isNotEmpty()) messages.upsertAll(changed.map { node ->
            node.message.toEntity(node.owner.value, persisted[node.message.id.value]?.createdAtMillis ?: now)
                .copy(parentId = node.parentId?.value)
        })
        // A deleted owner remains only while a surviving conversation needs its rows.
        val owners = next.nodes.map { it.owner.value }.toSet()
        conversations.findAllIncludingDeleted().filter { it.isDeleted && it.id !in owners }
            .forEach { check(conversations.deleteById(it.id) == 1) }
    }
}
