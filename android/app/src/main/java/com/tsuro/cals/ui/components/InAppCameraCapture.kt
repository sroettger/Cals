package com.tsuro.cals.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.tsuro.cals.ui.theme.CalsBackground
import com.tsuro.cals.ui.theme.CalsBorder
import com.tsuro.cals.ui.theme.CalsElevated
import com.tsuro.cals.ui.theme.CalsForeground
import com.tsuro.cals.ui.theme.CalsMint
import com.tsuro.cals.ui.theme.CalsMuted
import java.io.File

const val MAX_UPLOAD_PHOTOS = 5

data class StagedPhoto(
    val id: String,
    val uploadJpegBase64: String,
    val thumbWebpBytes: ByteArray,
)

@Composable
fun InAppCameraCapture(
    promptHint: String,
    stagedPhotos: List<StagedPhoto> = emptyList(),
    processingPhotos: Boolean = false,
    enabled: Boolean = true,
    maxPhotos: Int = MAX_UPLOAD_PHOTOS,
    analyzeButtonLabel: (count: Int) -> String = { count ->
        if (count == 1) "Analyze 1 Photo" else "Analyze $count Photos"
    },
    onInstantCaptureFile: (File) -> Unit,
    onStageCapturedFile: (File) -> Unit,
    onStagePickedUris: (List<Uri>) -> Unit,
    onRemoveStagedPhoto: (String) -> Unit,
    onClearStagedPhotos: () -> Unit,
    onAnalyzeStagedPhotos: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPerm = granted
    }

    val multiGalleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(MAX_UPLOAD_PHOTOS)
    ) { uris ->
        if (uris.isNotEmpty()) {
            onStagePickedUris(uris)
        }
    }

    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }

    fun triggerCameraSnap(onSaved: (File) -> Unit) {
        val tempFile = File(context.cacheDir, "capture_${System.nanoTime()}.jpg")
        val opts = ImageCapture.OutputFileOptions.Builder(tempFile).build()
        imageCapture.takePicture(
            opts,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    onSaved(tempFile)
                }

                override fun onError(exception: ImageCaptureException) {
                    runCatching { tempFile.delete() }
                }
            },
        )
    }

    val controlsEnabled = enabled && !processingPhotos
    val canAddMore = stagedPhotos.size < maxPhotos

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (stagedPhotos.isEmpty()) 245.dp else 210.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(CalsElevated),
            contentAlignment = Alignment.Center,
        ) {
            if (hasCameraPerm) {
                val previewView = remember {
                    PreviewView(context).apply {
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                    }
                }
                DisposableEffect(lifecycleOwner) {
                    val future = ProcessCameraProvider.getInstance(context)
                    val executor = ContextCompat.getMainExecutor(context)
                    val listener = Runnable {
                        runCatching {
                            val provider = future.get()
                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            provider.unbindAll()
                            provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                imageCapture,
                            )
                        }
                    }
                    future.addListener(listener, executor)
                    onDispose {
                        runCatching {
                            if (future.isDone) future.get().unbindAll()
                        }
                    }
                }

                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize(),
                )

                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp),
                    shape = RoundedCornerShape(999.dp),
                    color = CalsElevated.copy(alpha = 0.84f),
                ) {
                    Text(
                        text = promptHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = CalsMuted,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
            } else {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CameraAlt,
                        contentDescription = null,
                        tint = CalsMint,
                        modifier = Modifier.size(34.dp),
                    )
                    Text(
                        text = promptHint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = CalsMuted,
                    )
                    Button(
                        onClick = { permLauncher.launch(Manifest.permission.CAMERA) },
                        enabled = controlsEnabled,
                    ) {
                        Text("Enable Camera")
                    }
                }
            }
        }

        if (stagedPhotos.isEmpty() && !processingPhotos) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasCameraPerm) {
                    Button(
                        onClick = { triggerCameraSnap(onInstantCaptureFile) },
                        enabled = controlsEnabled,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CalsMint,
                            contentColor = Color(0xFF062317),
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1.15f)
                            .height(48.dp),
                    ) {
                        Icon(Icons.Outlined.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Snap & Analyze", fontWeight = FontWeight.SemiBold)
                    }

                    OutlinedButton(
                        onClick = { triggerCameraSnap(onStageCapturedFile) },
                        enabled = controlsEnabled,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, CalsBorder),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(48.dp),
                    ) {
                        Icon(Icons.Outlined.AddAPhoto, contentDescription = null, modifier = Modifier.size(17.dp), tint = CalsMint)
                        Spacer(Modifier.width(5.dp))
                        Text("Multi")
                    }
                }

                OutlinedButton(
                    onClick = {
                        multiGalleryLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    enabled = controlsEnabled,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, CalsBorder),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier
                        .let { if (hasCameraPerm) it else it.weight(1f) }
                        .height(48.dp),
                ) {
                    Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Gallery")
                }
            }
        } else {
            // Multi-photo staging tray + primary Analyze N Photos CTA
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CalsElevated),
                border = BorderStroke(1.dp, CalsMint.copy(alpha = 0.4f)),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (processingPhotos) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(15.dp),
                                    strokeWidth = 2.dp,
                                    color = CalsMint,
                                )
                            }
                            Text(
                                text = if (processingPhotos) {
                                    "Preparing photos (${stagedPhotos.size}/$maxPhotos)…"
                                } else {
                                    "Photos to analyze together (${stagedPhotos.size}/$maxPhotos)"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = CalsForeground,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (stagedPhotos.isNotEmpty()) {
                            TextButton(
                                onClick = onClearStagedPhotos,
                                enabled = controlsEnabled,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text("Clear", style = MaterialTheme.typography.labelMedium, color = CalsMuted)
                            }
                        }
                    }

                    if (stagedPhotos.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            itemsIndexed(stagedPhotos, key = { _, item -> item.id }) { idx, photo ->
                                Box(
                                    modifier = Modifier
                                        .size(76.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(CalsBackground),
                                ) {
                                    AsyncImage(
                                        model = photo.thumbWebpBytes,
                                        contentDescription = "Photo ${idx + 1}",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = CalsBackground.copy(alpha = 0.78f),
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(4.dp),
                                    ) {
                                        Text(
                                            text = "#${idx + 1}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CalsMint,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                    }
                                    Surface(
                                        shape = CircleShape,
                                        color = CalsBackground.copy(alpha = 0.85f),
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(4.dp)
                                            .size(22.dp)
                                            .clickable(enabled = controlsEnabled) {
                                                onRemoveStagedPhoto(photo.id)
                                            },
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                Icons.Outlined.Close,
                                                contentDescription = "Remove photo ${idx + 1}",
                                                tint = CalsForeground,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (canAddMore) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (hasCameraPerm) {
                                OutlinedButton(
                                    onClick = { triggerCameraSnap(onStageCapturedFile) },
                                    enabled = controlsEnabled,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, CalsBorder),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Outlined.AddAPhoto, contentDescription = null, modifier = Modifier.size(16.dp), tint = CalsMint)
                                    Spacer(Modifier.width(6.dp))
                                    Text("+ Snap")
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    multiGalleryLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                enabled = controlsEnabled,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, CalsBorder),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("+ Gallery")
                            }
                        }
                    }
                }
            }

            Button(
                onClick = onAnalyzeStagedPhotos,
                enabled = controlsEnabled && stagedPhotos.isNotEmpty(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CalsMint,
                    contentColor = Color(0xFF062317),
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                Text(
                    text = analyzeButtonLabel(stagedPhotos.size.coerceAtLeast(1)),
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
