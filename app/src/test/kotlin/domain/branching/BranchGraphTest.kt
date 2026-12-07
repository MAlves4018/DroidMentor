package domain.branching

import domain.model.Conversation
import domain.model.Message
import domain.model.Role
import domain.model.identity.ConversationId
import domain.model.identity.MessageId
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class BranchGraphTest {
    private val source = ConversationId("original")
    private val branch = ConversationId("branch")
    private val nested = ConversationId("nested")
    private fun id(value: String) = MessageId(value)
    private fun message(value: String, sequence: Long, role: Role = Role.USER) =
        Message(id(value), role, value, sequence)
    private val original = Conversation(source, listOf(
        message("u1", 0), message("m1", 1, Role.MODEL),
        message("u2", 2), message("m2", 3, Role.MODEL),
    ))
    private val linear = BranchGraph(original.messages.mapIndexed { i, msg ->
        BranchNode(msg, original.messages.getOrNull(i - 1)?.id, source)
    }, mapOf(source to id("m2")))

    @Test fun branchPreservesSharedPrefixAndOriginalWithIndependentHeads() {
        val graph = linear.fork(source, id("u2"), branch)
        assertEquals(linear.nodes, graph.nodes)
        assertEquals(original.messages, graph.path(source))
        assertEquals(original.messages.take(3), graph.path(branch))
        val extended = graph.save(Conversation(branch, graph.path(branch) + message("new", 3, Role.MODEL)))
        assertEquals(branch, extended.nodes.single { it.message.id == id("new") }.owner)
        assertEquals(original.messages, extended.path(source))
        assertEquals(id("new"), extended.heads[branch])
    }

    @Test fun sharedEditCopiesOnlyEditedNodeAndKeepsOtherChatsIntact() {
        val graph = linear.fork(source, id("u2"), branch).fork(branch, id("m1"), nested)
        val edited = graph.rewrite(source, id("u1"), "Changed") { id("new") }
        assertEquals(listOf(id("new")), edited.path(source).map { it.id })
        assertEquals(graph.path(branch), edited.path(branch))
        assertEquals(graph.path(nested), edited.path(nested))
        assertFalse(edited.nodes.any { it.message.id == id("m2") })
        assertEquals(4, edited.nodes.size)
    }

    @Test fun privateEditStillUsesOriginalIdAndSequence() {
        val graph = linear.fork(source, id("m1"), branch)
        val edited = graph.rewrite(source, id("u2"), "Edited") { error("No copy needed") }
        assertEquals(original.rewriteUserMessage(id("u2"), "Edited").messages, edited.path(source))
        assertEquals(graph.path(branch), edited.path(branch))
    }

    @Test fun inheritedEditUsesNewOwnerEvenAfterSourceDeletion() {
        val graph = linear.fork(source, id("u2"), branch).delete(source)
        val edited = graph.rewrite(branch, id("u2"), "Edited") { id("new") }
        assertEquals(branch, edited.nodes.single { it.message.id == id("new") }.owner)
        assertFalse(edited.nodes.any { it.message.id == id("u2") })
        assertEquals(graph.path(branch).take(2), edited.path(branch).take(2))
    }

    @Test fun onlyUnreachableRowsAreRemovedOnDelete() {
        val graph = linear.fork(source, id("u2"), branch)
        assertEquals(original.messages.take(3), graph.delete(source).path(branch))
        assertEquals(3, graph.delete(source).nodes.size)
        assertEquals(original.messages, graph.delete(branch).path(source))
        assertTrue(graph.delete(source).delete(branch).nodes.isEmpty())
    }

    @Test fun linearSaveKeepsLegacyReplacementSemantics() {
        val replacement = original.rewriteUserMessage(id("u1"), "Changed")
        assertEquals(replacement.messages, linear.save(replacement).path(source))
    }

    @Test fun genericSaveCannotOverwriteSharedNodesOrReuseForeignIds() {
        val graph = linear.fork(source, id("u2"), branch)
        val branchPath = graph.path(branch)
        assertTrue(runCatching { graph.save(original.rewriteUserMessage(id("u1"), "Changed")) }.isFailure)
        assertTrue(runCatching { graph.save(Conversation(branch, listOf(message("m2", 0)))) }.isFailure)
        assertEquals(branchPath, graph.path(branch))
        // A retained owned row may have a larger sequence than the current head.
        val shortened = graph.save(original.copy(messages = original.messages.take(1)))
        assertEquals(3L, shortened.nextSequence(source))
    }

    @Test fun invalidGraphsAndOperationsAreRejected() {
        val invalidNodes = listOf(
            linear.nodes + linear.nodes.first(),
            linear.nodes.map { if (it.message.id == id("u1")) it.copy(parentId = id("missing")) else it },
            linear.nodes.map { if (it.message.id == id("u1")) it.copy(parentId = id("u1")) else it },
            linear.nodes.map { if (it.message.id == id("u1")) it.copy(parentId = id("m2")) else it },
        )
        invalidNodes.forEach { assertTrue(runCatching { BranchGraph(it, linear.heads) }.isFailure) }
        assertTrue(runCatching { BranchGraph(linear.nodes, mapOf(source to id("missing"))) }.isFailure)
        assertTrue(runCatching { BranchGraph(linear.nodes, mapOf(source to id("u1"))) }.isFailure)
        assertTrue(runCatching { linear.fork(source, id("missing"), branch) }.isFailure)
        assertTrue(runCatching { linear.rewrite(source, id("m1"), "No") { id("new") } }.isFailure)
        assertTrue(runCatching { linear.rewrite(source, id("u1"), " ") { id("new") } }.isFailure)
    }

    @Test fun randomOperationsMatchIndependentPaths() {
        val random = Random(81)
        var serial = 0
        var graph = BranchGraph(emptyList(), mapOf(source to null))
        val expected = linkedMapOf(source to emptyList<Message>())
        repeat(5000) {
            val chat = expected.keys.random(random)
            val path = expected.getValue(chat)
            when (random.nextInt(4)) {
                0 -> if (path.isNotEmpty() && expected.size < 20) {
                    val i = random.nextInt(path.size)
                    val new = ConversationId("c${++serial}")
                    graph = graph.fork(chat, path[i].id, new)
                    expected[new] = path.take(i + 1)
                }
                1 -> if (path.any { it.role == Role.USER }) {
                    val target = path.filter { it.role == Role.USER }.random(random)
                    val privateOwner = graph.nodes.single { it.message.id == target.id }.owner == chat &&
                        expected.none { (key, p) -> key != chat && p.any { it.id == target.id } }
                    val new = id("e${++serial}")
                    val msg = target.copy(id = if (privateOwner) target.id else new,
                        content = "edit$serial", sequence = if (privateOwner) target.sequence else graph.nextSequence(chat))
                    graph = graph.rewrite(chat, target.id, msg.content) { new }
                    expected[chat] = path.takeWhile { it.id != target.id } + msg
                }
                2 -> if (expected.size > 1) {
                    graph = graph.delete(chat)
                    expected.remove(chat)
                }
                else -> {
                    val msg = message("m${++serial}", graph.nextSequence(chat), if (random.nextBoolean()) Role.USER else Role.MODEL)
                    graph = graph.save(Conversation(chat, path + msg))
                    expected[chat] = path + msg
                }
            }
            assertEquals(expected.keys, graph.heads.keys)
            expected.forEach { (key, messages) -> assertEquals(messages, graph.path(key)) }
            assertEquals(expected.values.flatten().map { it.id }.toSet(), graph.nodes.map { it.message.id }.toSet())
        }
    }
}
