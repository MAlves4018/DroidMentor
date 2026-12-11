package ui.chat.components.message

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import domain.model.ImageAttachment
import data.local.image.ImageFileStore
import platform.image.AndroidImageInspector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun ImageAttachmentPreview(image: ImageAttachment, modifier: Modifier = Modifier.size(72.dp)) {
    val context = LocalContext.current.applicationContext
    val preview by produceState<Pair<Boolean, Bitmap?>>(false to null, image) {
        value = false to null
        val bitmap = withContext(Dispatchers.IO) {
            val bytes = try { ImageFileStore(File(context.noBackupFilesDir, "message-images"), AndroidImageInspector).read(image) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { return@withContext null }
            var sample = 1
            while (maxOf(image.width, image.height) / sample > 512) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }
        value = true to bitmap
    }
    val ready = preview.second
    if (ready != null) Image(ready.asImageBitmap(), contentDescription = image.displayName,
        modifier = modifier, contentScale = ContentScale.Fit)
    else Text(if (preview.first) "Image preview unavailable" else "Loading image…")
}
