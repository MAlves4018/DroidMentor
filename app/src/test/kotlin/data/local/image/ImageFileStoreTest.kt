package data.local.image

import domain.model.ImageAttachment
import domain.repository.ImageSource
import org.junit.Assert.*
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO

class ImageFileStoreTest {
    @Test fun importRejectCorruptionAndCollectOnlyOrphans() {
        val root = Files.createTempDirectory("droidmentor-image-test").toFile()
        val png = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(5, 7, BufferedImage.TYPE_INT_RGB), "png", it) }.toByteArray()
        val store = ImageFileStore(root, ImageInspector { f ->
            val bitmap = ImageIO.read(f) ?: throw ImageStorageException("Corrupt image")
            InspectedImage("image/png", bitmap.width, bitmap.height)
        })
        fun source(data: ByteArray, mime: String = "image/png") = ImageSource("image.png", mime, { data.inputStream() })
        try {
            val retained = store.import(source(png))
            assertArrayEquals(png, store.read(retained)); assertEquals(5, retained.width)
            assertTrue(runCatching { store.import(source(byteArrayOf(1,2))) }.isFailure)
            assertTrue(runCatching { store.import(source(png, "image/jpeg")) }.isFailure)
            assertTrue(runCatching { store.import(source(ByteArray(ImageAttachment.MAX_BYTES.toInt() + 1))) }.isFailure)
            assertEquals(1, root.listFiles()!!.size)
            store.file(retained).writeBytes(png.clone().also { it[0] = 0 })
            assertTrue(runCatching { store.read(retained) }.isFailure)
            store.file(retained).writeBytes(png)
            val orphan = store.import(source(png))
            val unmanaged = File(root, "unmanaged.txt").apply { writeText("keep") }
            store.sweep(setOf(retained.id))
            assertTrue(store.file(retained).exists()); assertFalse(store.file(orphan).exists()); assertTrue(unmanaged.exists())
        } finally { root.deleteRecursively() }
    }
}
