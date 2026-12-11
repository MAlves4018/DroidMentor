package ui.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import domain.repository.ImageSource
import java.io.File
import java.util.UUID

/** OS-owned selection; no broad media/storage or camera permission. */
@Composable
fun ImageIntakeHost(viewModel: ActiveChatViewModel, onFailure: (String) -> Unit,
    content: @Composable (openImageChooser: () -> Unit) -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val owner = viewModel.conversationId.value
    var chooser by rememberSaveable(owner) { mutableStateOf(false) }
    var cameraName by rememberSaveable(owner) { mutableStateOf<String?>(null) }
    var cameraOwner by rememberSaveable(owner) { mutableStateOf<String?>(null) }
    var galleryOwner by rememberSaveable(owner) { mutableStateOf<String?>(null) }
    val cameraDir = File(app.cacheDir, "camera-intake")
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val target = galleryOwner; galleryOwner = null
        if (uri != null && target == owner) {
            val resolver = app.contentResolver
            viewModel.acceptImage(ImageSource("Selected image", null,
                open = { requireNotNull(resolver.openInputStream(uri)) }))
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val name = cameraName; val target = cameraOwner; cameraName = null; cameraOwner = null
        val file = name?.takeIf { it.matches(Regex("capture-[0-9a-f-]{36}\\.jpg")) }?.let { File(cameraDir, it) }
        if (file != null) {
            if (success && target == owner) viewModel.acceptImage(ImageSource("Camera image", null,
                open = { file.inputStream() }, dispose = { file.delete() }))
            else file.delete()
        }
    }
    content { if (viewModel.canPickImage() && cameraName == null && galleryOwner == null) chooser = true }
    if (chooser) AlertDialog(onDismissRequest = { chooser = false }, title = { Text("Attach an image") },
        text = { Text("Choose a photo or take a picture. The selected image will be sent to Gemini with your message.") },
        confirmButton = {
            TextButton(onClick = {
                chooser = false
                if (!viewModel.canPickImage()) return@TextButton
                galleryOwner = owner
                try { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                catch (_: Exception) { galleryOwner = null; onFailure("Photo picker unavailable") }
            }) { Text("Gallery") }
        }, dismissButton = {
            TextButton(onClick = {
                chooser = false
                if (!viewModel.canPickImage()) return@TextButton
                var file: File? = null
                try {
                    cameraDir.mkdirs()
                    file = File(cameraDir, "capture-${UUID.randomUUID()}.jpg")
                    check(file.createNewFile())
                    val uri = FileProvider.getUriForFile(context, "${app.packageName}.image-intake", file)
                    cameraName = file.name; cameraOwner = owner
                    camera.launch(uri)
                } catch (_: Exception) {
                    file?.delete(); cameraName = null; cameraOwner = null
                    onFailure("Camera unavailable")
                }
            }) { Text("Camera") }
        })
}
