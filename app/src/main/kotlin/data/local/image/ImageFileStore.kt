package data.local.image

import domain.model.ImageAttachment
import domain.repository.ImageSource
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

class ImageStorageException(message: String) : IOException(message)
data class InspectedImage(val mimeType: String, val width: Int, val height: Int)
fun interface ImageInspector { fun inspect(file: File): InspectedImage }

/** No URI dependency after copying. File names never originate from external input. */
class ImageFileStore(private val directory: File, private val inspector: ImageInspector) {
    fun import(source: ImageSource): ImageAttachment {
        if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory) throw ImageStorageException("Cannot create image store")
        val id = UUID.randomUUID().toString()
        val temporary = File.createTempFile("import-", ".tmp", directory)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            source.open().use { input -> temporary.outputStream().use { output ->
                val buffer = ByteArray(32768)
                while (true) {
                    if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException("Image import interrupted")
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count == 0) throw ImageStorageException("Invalid input stream")
                    size += count
                    if (size > ImageAttachment.MAX_BYTES) throw ImageStorageException("Image exceeds 8 MiB")
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                }
            } }
            val info = inspector.inspect(temporary)
            val declared = source.declaredMimeType?.lowercase()?.substringBefore(';')?.trim()
            if (declared != null && declared !in setOf("application/octet-stream", "image/*") && declared != info.mimeType)
                throw ImageStorageException("Image type does not match content")
            val attachment = ImageAttachment(id, source.displayName.filterNot { it.isISOControl() }.take(120).ifBlank { "Image" },
                info.mimeType, size, digest.digest().hex(), info.width, info.height)
            if (!temporary.renameTo(file(attachment))) throw ImageStorageException("Cannot publish image file")
            return attachment
        } finally { temporary.delete() }
    }
    fun file(attachment: ImageAttachment): File = File(directory, "${attachment.id}.img")
    fun read(attachment: ImageAttachment): ByteArray {
        val file = file(attachment)
        if (!file.isFile || file.length() != attachment.byteCount) throw ImageStorageException("Image missing or changed")
        val bytes = file.inputStream().use { input ->
            val data = ByteArray(attachment.byteCount.toInt())
            var offset = 0
            while (offset < data.size) {
                val n = input.read(data, offset, data.size - offset)
                if (n <= 0) throw ImageStorageException("Image truncated")
                offset += n
            }
            if (input.read() != -1) throw ImageStorageException("Image changed")
            data
        }
        if (MessageDigest.getInstance("SHA-256").digest(bytes).hex() != attachment.sha256) throw ImageStorageException("Image integrity check failed")
        return bytes
    }
    /** Caller serializes imports and metadata GC. Only managed file names are eligible. */
    fun sweep(retainedIds: Set<String>) {
        directory.listFiles().orEmpty().filter { it.isFile }.forEach { file ->
            val id = file.name.removeSuffix(".img")
            if ((file.name.endsWith(".img") && id.matches(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) && id !in retainedIds) ||
                (file.name.startsWith("import-") && file.name.endsWith(".tmp"))) file.delete()
        }
    }
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it.toInt() and 255) }
}
