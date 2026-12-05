package data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import data.local.room.DroidMentorDatabase
import domain.model.Conversation
import domain.model.Message
import domain.model.Role
import domain.model.identity.ConversationId
import domain.model.identity.MessageId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import platform.navigation.DroidMentorDestination
import platform.navigation.DroidMentorNavigator
import ui.historyChat.ChatHistoryAction
import ui.historyChat.HistoryEffect
import ui.historyChat.HistoryViewModel
import ui.navigation.NavigationAction

@RunWith(AndroidJUnit4::class)
class RoomIndependentBranchesTest {
    private lateinit var context: Context
    private lateinit var name: String
    private lateinit var db: DroidMentorDatabase
    private lateinit var repo: RoomConversationRepository

    @Before fun setup() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        name = "independent-branches-${UUID.randomUUID()}.db"
        open()
    }

    private fun open() {
        db = Room.databaseBuilder(context, DroidMentorDatabase::class.java, name).build()
        repo = RoomConversationRepository(db)
        runBlocking { repo.initialize() }
    }

    private fun reopen() { db.close(); open() }
    @After fun cleanup() { db.close(); context.deleteDatabase(name) }

    private fun id(value: String) = MessageId(value)
    private fun msg(value: String, seq: Long, role: Role = Role.USER) = Message(id(value), role, value, seq)
    private suspend fun seed(): Conversation = repo.create().copy(messages = listOf(
        msg("u1", 0), msg("m1", 1, Role.MODEL), msg("u2", 2), msg("m2", 3, Role.MODEL),
    )).also { repo.save(it) }
    private suspend fun append(chat: ConversationId, value: String, role: Role): Conversation {
        val current = requireNotNull(repo.find(chat))
        return current.append(msg(value, repo.nextSequence(current), role)).also { repo.save(it) }
    }

    @Test fun forkDoesNotCopyRowsAndEachHistoryEntryOpensExactPath() = runBlocking {
        val original = seed()
        val branch = repo.branchFrom(original, id("u2"))
        assertNotEquals(original.id, branch.id)
        assertEquals("Branch u1", branch.title)
        assertEquals(original.messages.take(3), branch.messages)
        assertEquals(original, repo.find(original.id))
        assertEquals(4, db.messageDao().findAll().size)
        val completed = append(branch.id, "branch-answer", Role.MODEL)
        val row = db.messageDao().findById(branch.id.value, "branch-answer")!!
        assertEquals("u2", row.parentId)
        assertEquals(3L, row.sequence)
        assertTrue(repo.activate(branch.id))
        reopen()
        assertEquals(branch.id, repo.resumableId())
        assertEquals(completed, repo.find(branch.id))
        assertEquals(original, repo.find(original.id))
        assertTrue(repo.activate(original.id))
        assertEquals(original.id, repo.activeId)
    }

    @Test fun sharedEditAndNestedBranchPreserveAllOtherPaths() = runBlocking {
        val original = seed()
        val branch = repo.branchFrom(original, id("u2"))
        val extended = append(branch.id, "branch-answer", Role.MODEL)
        val nested = repo.branchFrom(extended, id("branch-answer"))
        val edited = repo.rewriteUserMessage(original.id, id("u1"), "Changed root")
        assertEquals(1, edited.messages.size)
        assertNotEquals(id("u1"), edited.messages.single().id)
        assertEquals(extended, repo.find(branch.id))
        assertEquals(nested, repo.find(nested.id))
        assertNull(db.messageDao().findById(original.id.value, "m2"))
        assertNotNull(db.messageDao().findById(original.id.value, "u1"))
        reopen()
        assertEquals(edited, repo.find(original.id))
        assertEquals(extended, repo.find(branch.id))
        assertEquals(nested, repo.find(nested.id))
    }

    @Test fun deleteOriginalDoesNotCascadeIntoBranchAndLastDeleteReclaimsRows() = runBlocking {
        val original = seed()
        val branch = repo.branchFrom(original, id("m1"))
        val extended = append(branch.id, "branch-user", Role.USER)
        repo.activate(branch.id)
        repo.delete(original.id)
        assertNull(repo.find(original.id))
        assertFalse(repo.activate(original.id))
        assertEquals(listOf(extended), repo.conversations)
        assertEquals(branch.id, repo.activeId)
        assertEquals(listOf("u1", "m1"), db.messageDao().findByConversationId(original.id.value).map { it.id })
        assertTrue(db.conversationDao().findAllIncludingDeleted().single { it.id == original.id.value }.isDeleted)
        reopen()
        assertEquals(extended, repo.find(branch.id))
        repo.delete(branch.id)
        assertTrue(db.messageDao().findAll().isEmpty())
        assertTrue(db.conversationDao().findAllIncludingDeleted().isEmpty())
    }

    @Test fun deleteFailureRollsBackHeadAndOwnerMetadata() = runBlocking {
        val original = seed()
        val branch = repo.branchFrom(original, id("u2"))
        val messages = db.messageDao().findAll().associateBy { it.id }
        val entities = db.conversationDao().findAllIncludingDeleted().associateBy { it.id }
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER fail_delete BEFORE DELETE ON messages BEGIN SELECT RAISE(ABORT, 'injected'); END")
        try {
            assertTrue(runCatching { repo.delete(original.id) }.isFailure)
            assertTrue(runCatching { repo.rewriteUserMessage(original.id, id("u1"), "Failed") }.isFailure)
        } finally { db.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_delete") }
        assertEquals(messages, db.messageDao().findAll().associateBy { it.id })
        assertEquals(entities, db.conversationDao().findAllIncludingDeleted().associateBy { it.id })
        assertEquals(original, repo.find(original.id))
        assertEquals(branch, repo.find(branch.id))
    }

    @Test fun retainedPrefixWithMoreThan998DeletedRowsWorks() = runBlocking {
        val original = repo.create().copy(messages = (0L..1204L).map { msg("m$it", it) })
        repo.save(original)
        val branch = repo.branchFrom(original, id("m2"))
        repo.delete(original.id)
        assertEquals(branch.messages, repo.find(branch.id)?.messages)
        assertEquals(3, db.messageDao().findAll().size)
        repo.delete(branch.id)
        assertTrue(db.messageDao().findAll().isEmpty())
    }

    @Test fun historyOpensExactConversationAndIgnoresDelayedNavigationFromOtherScreen() = runBlocking {
        val original = seed()
        val branch = repo.branchFrom(original, id("m1"))
        val history = HistoryViewModel(repo)
        val entries = history.uiState.value.groups.flatMap { it.conversations }
        assertEquals(setOf(original.id.value, branch.id.value), entries.map { it.id }.toSet())
        assertEquals("Branch u1", entries.single { it.id == branch.id.value }.title)
        val nav = DroidMentorNavigator(listOf(DroidMentorDestination.Title,
            DroidMentorDestination.ActiveChat(original.id)), repo)
        val effect = history.onAction(ChatHistoryAction.OpenConversation(branch.id.value)) as HistoryEffect.Navigate
        nav.handle(effect.action)
        assertEquals(branch.id, nav.currentConversationId)
        nav.handle(NavigationAction.OpenSettings)
        nav.handle(NavigationAction.OpenConversation(original.id, fromConversationId = branch.id))
        assertEquals(DroidMentorDestination.Settings, nav.currentDestination)
        nav.handle(NavigationAction.OpenConversation(original.id))
        assertEquals(original.id, nav.currentConversationId)
        assertEquals(original, repo.find(original.id))
    }
}
