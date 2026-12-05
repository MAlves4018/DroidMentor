package domain.branching

import domain.model.Conversation
import domain.model.Message
import domain.model.identity.ConversationId
import domain.model.identity.MessageId

/** The owner is the conversation that stored the row, not every conversation that uses it. */
data class BranchNode(val message: Message, val parentId: MessageId?, val owner: ConversationId)

/** A shared message forest. Each visible conversation has its own exact head. */
internal class BranchGraph(val nodes: List<BranchNode>, val heads: Map<ConversationId, MessageId?>) {
    private val byId = nodes.associateBy { it.message.id }

    init {
        require(byId.size == nodes.size)
        require(nodes.map { it.owner to it.message.sequence }.distinct().size == nodes.size)
        require(nodes.all { node -> node.parentId == null ||
            byId[node.parentId]?.message?.sequence?.let { it < node.message.sequence } == true })
        require(heads.values.all { it == null || it in byId })
        require(reachable(heads.values).size == nodes.size) { "Unreachable messages" }
    }

    fun path(id: ConversationId): List<Message> {
        require(id in heads) { "Unknown conversation" }
        return generateSequence(heads[id]?.let(byId::get)) { it.parentId?.let(byId::get) }
            .map { it.message }.toList().asReversed()
    }

    fun nextSequence(id: ConversationId): Long = maxOf(
        path(id).lastOrNull()?.sequence ?: -1L,
        nodes.filter { it.owner == id }.maxOfOrNull { it.message.sequence } ?: -1L,
    ) + 1L

    fun fork(source: ConversationId, target: MessageId, newId: ConversationId): BranchGraph {
        require(newId !in heads && nodes.none { it.owner == newId })
        require(path(source).any { it.id == target })
        return BranchGraph(nodes, heads + (newId to target))
    }

    /** Keep legacy snapshot replacement, but never mutate another conversation's path. */
    fun save(conversation: Conversation): BranchGraph {
        val id = conversation.id
        val oldPath = path(id).map { it.id }.toSet()
        val protected = reachable(heads.filterKeys { it != id }.values)
        val replacements = conversation.messages.mapIndexed { i, message ->
            val previous = byId[message.id]
            val parent = conversation.messages.getOrNull(i - 1)?.id
            require(previous == null || message.id in oldPath) { "Message ID belongs to another path" }
            val node = BranchNode(message, parent, previous?.owner ?: id)
            require(previous == null || (previous.owner == id && message.id !in protected) || node == previous) {
                "Cannot modify a shared message through save"
            }
            node
        }
        val ids = replacements.map { it.message.id }.toSet()
        return retain(nodes.filterNot { it.message.id in ids } + replacements,
            heads + (id to conversation.messages.lastOrNull()?.id))
    }

    /** Edit truncates only this conversation. Shared/inherited messages are copied on write. */
    fun rewrite(id: ConversationId, target: MessageId, text: String, newId: () -> MessageId): BranchGraph {
        val rewritten = Conversation(id, path(id)).rewriteUserMessage(target, text)
        val node = byId.getValue(target)
        val shared = target in reachable(heads.filterKeys { it != id }.values)
        if (!shared && node.owner == id) return save(rewritten)
        val replacement = rewritten.messages.last().copy(id = newId(), sequence = nextSequence(id))
        require(replacement.id !in byId)
        return save(rewritten.copy(messages = rewritten.messages.dropLast(1) + replacement))
    }

    fun delete(id: ConversationId): BranchGraph = retain(nodes, heads - id)

    private fun reachable(from: Collection<MessageId?>): Set<MessageId> = reachable(nodes, from)

    private fun retain(candidates: List<BranchNode>, nextHeads: Map<ConversationId, MessageId?>): BranchGraph {
        val keep = reachable(candidates, nextHeads.values)
        return BranchGraph(candidates.filter { it.message.id in keep }, nextHeads)
    }

    companion object {
        private fun reachable(nodes: List<BranchNode>, from: Collection<MessageId?>): Set<MessageId> {
            val byId = nodes.associateBy { it.message.id }
            val result = mutableSetOf<MessageId>()
            for (head in from) {
                var id = head
                while (id != null && result.add(id)) {
                    id = requireNotNull(byId[id]) { "Missing message" }.parentId
                }
            }
            return result
        }
    }
}
