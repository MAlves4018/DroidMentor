package ui.chat.model

import domain.model.ImageAttachment

/** Minimal attachment representation needed by the W1 Active Chat surface. */
data class ChatAttachmentUi(
    val displayName: String,
    val image: ImageAttachment? = null,
)
