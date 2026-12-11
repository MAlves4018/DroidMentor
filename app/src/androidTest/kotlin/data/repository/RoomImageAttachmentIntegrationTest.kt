package data.repository

import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import data.local.image.ImageFileStore
import data.local.room.DroidMentorDatabase
import domain.model.Conversation
import domain.model.ImageAttachment
import domain.model.Message
import domain.model.Role
import domain.model.identity.MessageId
import domain.repository.ImageSource
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import platform.image.AndroidImageInspector
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class RoomImageAttachmentIntegrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "images-${UUID.randomUUID()}.db"
    private val directory = File(context.cacheDir, "images-${UUID.randomUUID()}")
    private val files = ImageFileStore(directory, AndroidImageInspector)
    private lateinit var database: DroidMentorDatabase
    private lateinit var repo: RoomConversationRepository

    @Before fun open() {
        database = Room.databaseBuilder(context, DroidMentorDatabase::class.java, name).build()
        repo = RoomConversationRepository(database, files)
        runBlocking { repo.initialize() }
    }
    @After fun close() { database.close(); context.deleteDatabase(name); directory.deleteRecursively() }

    private fun png(): ByteArray {
        val bitmap = Bitmap.createBitmap(8, 6, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().use { output ->
            try { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)); output.toByteArray() }
            finally { bitmap.recycle() }
        }
    }
    private fun source(bytes: ByteArray = png()) = ImageSource("picture.png", "image/png", { bytes.inputStream() })
    private suspend fun send(c: Conversation, image: ImageAttachment): Conversation {
        val updated = c.append(Message(MessageId("image-user"), Role.USER, "", repo.nextSequence(c), image))
        repo.save(updated)
        return updated
    }

    @Test fun draftRestoresAndTransfersIntoMessageWithoutStoringBytes() = runBlocking {
        val c = repo.create()
        val bytes = png()
        val image = repo.stageImage(c.id, null, source(bytes))
        database.close(); open()
        assertEquals(image, repo.draftImage(c.id))
        assertArrayEquals(bytes, files.read(image))
        val updated = send(c, image)
        assertNull(repo.draftImage(c.id))
        assertEquals(image, database.messageDao().findAll().single().attachment)
        assertNull(database.conversationDao().findById(c.id.value)!!.draftImage)
        database.close(); open()
        assertEquals(updated, repo.find(c.id))
        assertArrayEquals(bytes, files.read(image))
    }

    @Test fun sharedImageSurvivesEditAndDeleteUntilLastBranchDisappears() = runBlocking {
        val c = repo.create()
        val image = repo.stageImage(c.id, null, source())
        val original = send(c, image)
        val branch = repo.branchFrom(original, original.messages.last().id)
        val nested = repo.branchFrom(branch, branch.messages.last().id)
        val edited = repo.rewriteUserMessage(c.id, original.messages.last().id, "New caption")
        assertNotEquals(original.messages.single().id, edited.messages.single().id)
        assertEquals(image, edited.messages.single().attachment)
        assertEquals(branch, repo.find(branch.id))
        assertEquals(nested, repo.find(nested.id))
        repo.delete(c.id)
        assertTrue(files.file(image).exists())
        repo.delete(branch.id)
        database.close(); open()
        assertEquals(nested, repo.find(nested.id))
        assertTrue(files.file(image).exists())
        repo.delete(nested.id)
        assertFalse(files.file(image).exists())
        assertTrue(database.messageDao().findAll().isEmpty())
    }

    @Test fun invalidReplacementAndStaleSendCannotDiscardCurrentDraft() = runBlocking {
        val c = repo.create()
        val first = repo.stageImage(c.id, null, source())
        assertTrue(runCatching { repo.stageImage(c.id, first, source(byteArrayOf(1, 2))) }.isFailure)
        assertEquals(first, repo.draftImage(c.id))
        val second = repo.stageImage(c.id, first, source())
        assertFalse(files.file(first).exists())
        assertTrue(runCatching { send(c, first) }.isFailure)
        assertEquals(second, repo.draftImage(c.id))
        assertEquals(c, repo.find(c.id))
        repo.removeImage(c.id, second)
        assertFalse(files.file(second).exists())
        assertNull(repo.draftImage(c.id))
    }

    @Test fun transactionFailureRetainsDraftAndStartupSweepsOnlyOrphan() = runBlocking {
        val c = repo.create()
        val image = repo.stageImage(c.id, null, source())
        val orphan = files.import(source())
        repo.initialize()
        assertFalse(files.file(orphan).exists())
        val sql = database.openHelper.writableDatabase
        sql.execSQL("CREATE TRIGGER reject_attachment BEFORE INSERT ON messages BEGIN SELECT RAISE(ABORT, 'test'); END")
        assertTrue(runCatching { send(c, image) }.isFailure)
        repo.initialize()
        assertEquals(image, repo.draftImage(c.id))
        assertTrue(files.file(image).exists())
        assertTrue(repo.find(c.id)!!.messages.isEmpty())
        sql.execSQL("DROP TRIGGER reject_attachment")
        send(c, image)
        assertNull(repo.draftImage(c.id))
    }

    @Test fun deletingRenamedPinnedSourceClearsTombstoneButPreservesBranchAndImage() = runBlocking {
        val c = repo.create()
        val image = repo.stageImage(c.id, null, source())
        val original = send(c, image)
        repo.rename(c.id, "Private source title")
        repo.setPinned(c.id, true)
        val draft = repo.stageImage(c.id, null, source())
        val branch = repo.branchFrom(original, original.messages.single().id)
        assertNull(repo.draftImage(branch.id))
        assertNull(repo.findMetadata(branch.id)!!.customTitle)
        assertFalse(repo.findMetadata(branch.id)!!.isPinned)
        repo.rename(branch.id, "Independent branch")
        repo.setPinned(branch.id, true)
        val extended = branch.append(Message(MessageId("branch-reply"), Role.MODEL, "Branch response", repo.nextSequence(branch)))
        repo.save(extended)
        val branchMetadata = repo.findMetadata(branch.id)
        repo.delete(c.id)
        assertNull(repo.find(c.id))
        assertNull(repo.findMetadata(c.id))
        val owner = database.conversationDao().findAllIncludingDeleted().single { it.id == c.id.value }
        assertTrue(owner.isDeleted)
        assertNull(owner.customTitle)
        assertFalse(owner.isPinned)
        assertNull(owner.draftImage)
        assertFalse(files.file(draft).exists())
        assertTrue(files.file(image).exists())
        database.close(); open()
        assertEquals(extended, repo.find(branch.id))
        assertEquals(branchMetadata, repo.findMetadata(branch.id))
        assertTrue(files.file(image).exists())
        repo.delete(branch.id)
        assertFalse(files.file(image).exists())
    }
}
