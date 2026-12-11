package platform.image

import android.graphics.BitmapFactory
import data.local.image.ImageInspector
import data.local.image.ImageStorageException
import data.local.image.InspectedImage
import domain.model.ImageAttachment
import java.io.File

object AndroidImageInspector : ImageInspector {
    override fun inspect(file: File): InspectedImage {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val mime = bounds.outMimeType ?: throw ImageStorageException("Unsupported or corrupt image")
        val w = bounds.outWidth; val h = bounds.outHeight
        if (mime !in ImageAttachment.SUPPORTED_TYPES || w !in 1..ImageAttachment.MAX_SIDE ||
            h !in 1..ImageAttachment.MAX_SIDE || w.toLong() * h > ImageAttachment.MAX_PIXELS)
            throw ImageStorageException("Unsupported image type or dimensions")
        var sample = 1
        while (maxOf(w, h) / sample > 1024) sample *= 2
        val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw ImageStorageException("Cannot decode image")
        bitmap.recycle()
        return InspectedImage(mime, w, h)
    }
}
