package com.example.ui.components

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.example.ui.theme.AkOrangeAccent
import com.example.ui.theme.AkPurplePrimary
import java.io.File

class ImageSourcePickerController(
    private val showChooserState: MutableState<Boolean>,
    val launchCamera: () -> Unit,
    val launchGallery: () -> Unit
) {
    fun launchChooser() {
        showChooserState.value = true
    }
}

/**
 * Reusable zero-permission photo picker supporting both Camera capture (via FileProvider + TakePicture)
 * and Gallery selection (via Photo Picker PickVisualMedia).
 */
@Composable
fun rememberImageSourcePicker(
    title: String = "Select Photo Source",
    subtitle: String = "Click a live photo with Camera or choose an existing photo from Gallery.",
    onPickDocument: (() -> Unit)? = null,
    documentButtonLabel: String = "Choose PDF / File",
    onImagePicked: (Uri) -> Unit
): ImageSourcePickerController {
    val context = LocalContext.current
    val currentOnImagePicked by rememberUpdatedState(onImagePicked)
    val showChooserState = remember { mutableStateOf(false) }
    var pendingCameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            currentOnImagePicked(uri)
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        val capturedUri = pendingCameraUri
        pendingCameraUri = null
        if (success && capturedUri != null) {
            currentOnImagePicked(capturedUri)
        }
    }

    val launchCameraAction: () -> Unit = {
        runCatching {
            val cacheDir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
            val photoFile = File(cacheDir, "akm_cam_${System.currentTimeMillis()}.jpg")
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                photoFile
            )
            pendingCameraUri = contentUri
            cameraLauncher.launch(contentUri)
        }.onFailure {
            pendingCameraUri = null
            Toast.makeText(context, "Camera unavailable on this device", Toast.LENGTH_SHORT).show()
        }
    }

    val launchGalleryAction: () -> Unit = {
        galleryLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    if (showChooserState.value) {
        AlertDialog(
            onDismissRequest = { showChooserState.value = false },
            title = {
                Text(
                    text = title,
                    fontWeight = FontWeight.Black,
                    fontSize = 16.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = subtitle,
                        fontSize = 12.5.sp
                    )
                    Button(
                        onClick = {
                            showChooserState.value = false
                            launchCameraAction()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("photo_source_camera_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = "Take Photo with Camera",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Take Photo (Camera)",
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            showChooserState.value = false
                            launchGalleryAction()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("photo_source_gallery_btn"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = "Choose from Gallery",
                            modifier = Modifier.size(18.dp),
                            tint = AkPurplePrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Choose from Gallery",
                            fontWeight = FontWeight.Bold,
                            color = AkPurplePrimary
                        )
                    }
                    if (onPickDocument != null) {
                        OutlinedButton(
                            onClick = {
                                showChooserState.value = false
                                onPickDocument()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("photo_source_document_btn"),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.UploadFile,
                                contentDescription = documentButtonLabel,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = documentButtonLabel,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showChooserState.value = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    return remember(showChooserState, launchCameraAction, launchGalleryAction) {
        ImageSourcePickerController(
            showChooserState = showChooserState,
            launchCamera = launchCameraAction,
            launchGallery = launchGalleryAction
        )
    }
}
