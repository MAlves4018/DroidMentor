package domain.repository

import domain.model.ImageAttachment
import domain.model.identity.ConversationId
import java.io.InputStream

/** The URI is only used during import; dispose releases temporary camera files. */
class ImageSource(val displayName: String, val declaredMimeType: String?,
    val open: () -> InputStream, val dispose: () -> Unit = {})

interface ImageAttachmentRepository {
    val imagesEnabled: Boolean
    fun draftImage(id: ConversationId): ImageAttachment?
    suspend fun stageImage(id: ConversationId, expected: ImageAttachment?, source: ImageSource): ImageAttachment
    suspend fun removeImage(id: ConversationId, expected: ImageAttachment)
}
