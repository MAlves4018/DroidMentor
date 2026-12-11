package ui.chat

import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import data.local.image.ImageFileStore
import domain.repository.ImageSource
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import platform.image.AndroidImageInspector
import ui.chat.model.ChatAttachmentUi
import ui.chat.model.ChatMessageRole
import ui.chat.model.ChatMessageUi
import ui.theme.DroidMentorTheme
import java.io.ByteArrayOutputStream
import java.io.File

class ImageAttachmentUiTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun selectedImagePreviewRemoveAndSentImageRendering() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = ImageFileStore(File(context.noBackupFilesDir, "message-images"), AndroidImageInspector)
        val bitmap = Bitmap.createBitmap(8, 6, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream().use { output ->
            try { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)); output.toByteArray() }
            finally { bitmap.recycle() }
        }
        val image = store.import(ImageSource("attachment-fixture.png", "image/png", { bytes.inputStream() }))
        val attachment = ChatAttachmentUi(image.displayName, image)
        val state = mutableStateOf(ActiveChatUiState(attachmentDraft = attachment))
        val actions = mutableListOf<ActiveChatAction>()
        try {
            composeRule.setContent {
                DroidMentorTheme(darkTheme = false) {
                    ActiveChatScreen(state = state.value, onAction = {
                        actions.add(it)
                        if (it == ActiveChatAction.RemoveAttachmentClicked) state.value = state.value.copy(attachmentDraft = null)
                    }, onOpenHistory = {}, onOpenSettings = {}, onCopyText = {})
                }
            }
            composeRule.waitUntil(timeoutMillis = 5000) {
                composeRule.onAllNodesWithContentDescription(image.displayName).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(ActiveChatTestTags.SEND_ACTION).assertIsEnabled()
            composeRule.onNodeWithTag(ActiveChatTestTags.REMOVE_ATTACHMENT_ACTION).performClick()
            composeRule.runOnIdle { assertEquals(ActiveChatAction.RemoveAttachmentClicked, actions.last()) }
            composeRule.onNodeWithTag(ActiveChatTestTags.ATTACHMENT_DRAFT).assertDoesNotExist()
            composeRule.onNodeWithTag(ActiveChatTestTags.SEND_ACTION).assertIsNotEnabled()
            composeRule.runOnIdle {
                state.value = state.value.copy(messages = listOf(ChatMessageUi("image", ChatMessageRole.USER, "",
                    attachments = listOf(attachment))))
            }
            composeRule.waitUntil(timeoutMillis = 5000) {
                composeRule.onAllNodesWithContentDescription(image.displayName).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(ActiveChatTestTags.userMessage("image")).assertExists()
        } finally { store.file(image).delete() }
    }
}
