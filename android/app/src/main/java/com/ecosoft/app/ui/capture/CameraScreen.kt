package com.ecosoft.app.ui.capture

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ecosoft.app.core.designsystem.component.EcoPrimaryButton
import com.ecosoft.app.core.designsystem.component.EcoSecondaryButton
import com.ecosoft.app.core.designsystem.icon.EcoIcons
import com.ecosoft.app.core.designsystem.theme.EcoShape
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoType
import java.io.File
import java.util.UUID

/**
 * Camara (D4-T1): CameraX preview + shutter, flash toggle, gallery fallback and
 * explicit permission states. Only the back camera is used in v1.
 */
@Composable
fun CameraScreen(
    onClose: () -> Unit,
    onDraftReady: (String) -> Unit,
    viewModel: CameraViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var permissionRequested by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        cameraGranted = granted
        permissionRequested = true
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) viewModel.onGalleryPicked(uri)
    }
    fun openGallery() = galleryLauncher.launch(
        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
    )

    LaunchedEffect(state) {
        when (val current = state) {
            is CameraUiState.DraftReady -> {
                viewModel.consumeDraft()?.let(onDraftReady)
            }
            is CameraUiState.Failed -> {
                snackbar.showSnackbar(current.message)
                viewModel.dismissError()
            }
            else -> Unit
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest),
    ) {
        if (!cameraGranted) {
            PermissionContent(
                wasDenied = permissionRequested,
                onRequest = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                onGallery = ::openGallery,
                onClose = onClose,
            )
        } else {
            CameraContent(
                processing = state is CameraUiState.Processing,
                onClose = onClose,
                onGallery = ::openGallery,
                onCaptured = viewModel::onPhotoCaptured,
            )
        }
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(EcoSpacing.page),
        )
    }
}

@Composable
private fun PermissionContent(
    wasDenied: Boolean,
    onRequest: () -> Unit,
    onGallery: () -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(EcoSpacing.page),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = EcoIcons.Camera,
            contentDescription = null,
            modifier = Modifier.size(56.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(EcoSpacing.md))
        Text(
            text = "Necesitamos tu cámara",
            style = EcoType.titleMd,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(EcoSpacing.sm))
        Text(
            text = if (wasDenied) {
                "Puedes habilitar el permiso en los ajustes o elegir una foto de tu galería."
            } else {
                "Para reportar un punto de acumulación debemos verlo. También puedes elegir una foto de tu galería."
            },
            style = EcoType.bodyMd,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(EcoSpacing.lg))
        EcoPrimaryButton(text = "Permitir cámara", onClick = onRequest, fullWidth = true)
        Spacer(Modifier.height(EcoSpacing.sm))
        EcoSecondaryButton(text = "Elegir de galería", onClick = onGallery, fullWidth = true)
        Spacer(Modifier.height(EcoSpacing.sm))
        EcoSecondaryButton(text = "Volver", onClick = onClose, fullWidth = true)
    }
}

@Composable
private fun CameraContent(
    processing: Boolean,
    onClose: () -> Unit,
    onGallery: () -> Unit,
    onCaptured: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var autoFlash by remember { mutableStateOf(false) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var initialized by remember { mutableStateOf(false) }
    var initFailed by remember { mutableStateOf(false) }

    LaunchedEffect(autoFlash) {
        imageCapture?.flashMode = if (autoFlash) {
            ImageCapture.FLASH_MODE_AUTO
        } else {
            ImageCapture.FLASH_MODE_OFF
        }
    }

    DisposableEffect(Unit) {
        onDispose { provider?.unbindAll() }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    val future = ProcessCameraProvider.getInstance(ctx)
                    future.addListener({
                        runCatching {
                            val cameraProvider = future.get()
                            provider = cameraProvider
                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = surfaceProvider
                            }
                            val capture = ImageCapture.Builder()
                                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                .setTargetResolution(Size(1920, 1440))
                                .build()
                            cameraProvider.unbindAll()
                            cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                capture,
                            )
                            imageCapture = capture
                            initialized = true
                        }.onFailure { initFailed = true }
                    }, ContextCompat.getMainExecutor(ctx))
                }
            },
        )

        // Top bar: close + title + flash (64 dp, 48 dp targets)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
                .padding(horizontal = EcoSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                Icon(
                    EcoIcons.Close,
                    contentDescription = "Cerrar cámara",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = "Capturar residuos",
                style = EcoType.titleMd,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = { autoFlash = !autoFlash },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = if (autoFlash) EcoIcons.FlashOn else EcoIcons.FlashOff,
                    contentDescription = if (autoFlash) "Desactivar flash" else "Activar flash",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = EcoSpacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.92f),
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(
                    text = "Usa buena luz y encuadra todo el punto de acumulación",
                    style = EcoType.labelMd,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = EcoSpacing.md, vertical = EcoSpacing.sm),
                )
            }
            Spacer(Modifier.height(EcoSpacing.lg))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EcoSpacing.xl),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                // Gallery thumb target, 48×48 dp equivalent
                Surface(
                    onClick = onGallery,
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.9f),
                    modifier = Modifier
                        .size(48.dp)
                        .semantics { contentDescription = "Elegir de galería" },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            EcoIcons.PhotoLibrary,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }

                ShutterButton(
                    enabled = initialized && !processing,
                    processing = processing,
                    onClick = {
                        val capture = imageCapture ?: return@ShutterButton
                        val dir = File(context.cacheDir, "capture").apply { mkdirs() }
                        val file = File(dir, "capture-${UUID.randomUUID()}.jpg")
                        capture.takePicture(
                            ImageCapture.OutputFileOptions.Builder(file).build(),
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                    onCaptured(file.absolutePath)
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    // The VM only fails on its own pipeline; surface via file-less path
                                    onCaptured("")
                                }
                            },
                        )
                    },
                )

                Spacer(Modifier.size(48.dp))
            }
            if (initFailed) {
                Text(
                    text = "No pudimos abrir la cámara. Cierra otras apps e inténtalo de nuevo.",
                    style = EcoType.bodySm,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = EcoSpacing.sm),
                )
            }
        }
    }
}

@Composable
private fun ShutterButton(enabled: Boolean, processing: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = Color.Transparent,
        modifier = Modifier
            .size(80.dp)
            .semantics { contentDescription = "Tomar foto" },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onPrimary, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(
                        if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (processing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp,
                    )
                }
            }
        }
    }
}
