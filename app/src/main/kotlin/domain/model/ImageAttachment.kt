package domain.model

/** Durable metadata only. Bytes live in the app-owned image store, not Room. */
data class ImageAttachment(
    val id: String,
    val displayName: String,
    val mimeType: String,
    val byteCount: Long,
    val sha256: String,
    val width: Int,
    val height: Int,
) {
    init {
        require(id.matches(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")))
        require(displayName.isNotBlank() && displayName.length <= 120 && displayName.none { it.isISOControl() })
        require(mimeType in SUPPORTED_TYPES)
        require(byteCount in 1..MAX_BYTES)
        require(sha256.matches(Regex("[0-9a-f]{64}")))
        require(width in 1..MAX_SIDE && height in 1..MAX_SIDE && width.toLong() * height <= MAX_PIXELS)
    }
    companion object {
        const val MAX_BYTES = 8L * 1024 * 1024
        const val MAX_SIDE = 8192
        const val MAX_PIXELS = 24_000_000L
        val SUPPORTED_TYPES = setOf("image/jpeg", "image/png", "image/webp")
    }
}
