package domain.model

import domain.model.identity.MessageId

data class Message(
    val id: MessageId,
    val role: Role,
    val content: String,
    val sequence: Long,
    val attachment: ImageAttachment? = null,
) {
    init {
        require(content.isNotBlank() || (role == Role.USER && attachment != null)) {
            "Message content cannot be blank."
        }
        require(attachment == null || role == Role.USER) { "Only USER messages may attach images." }
        require(sequence >= 0L) {
            "Message sequence cannot be negative."
        }
    }
}
