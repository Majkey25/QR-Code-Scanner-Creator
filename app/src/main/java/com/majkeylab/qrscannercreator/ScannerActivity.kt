package com.majkeylab.qrscannercreator

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.os.BundleCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ScannerActivity : ComponentActivity() {
    private sealed interface Input {
        data object Scanner : Input
        data object Manual : Input
        data class Gallery(val image: Uri? = null) : Input
    }

    private var input by mutableStateOf<Input>(Input.Scanner)
    private var cameraGranted by mutableStateOf(false)
    private var galleryError by mutableStateOf<String?>(null)

    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            cameraGranted = granted
        }

    private val galleryPicker =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            input = if (uri == null) Input.Scanner else Input.Gallery(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState?.getBoolean(MANUAL_ENTRY_OPEN) == true) input = Input.Manual
        if (savedInstanceState?.containsKey(GALLERY_IMAGE) == true) {
            input = Input.Gallery(BundleCompat.getParcelable(savedInstanceState, GALLERY_IMAGE, Uri::class.java))
        }
        enableEdgeToEdge()
        setContent {
            QrTheme {
                val current = input
                if (current is Input.Gallery) {
                    current.image?.let { uri ->
                        LaunchedEffect(uri) { scanImage(uri) }
                    }
                    Column(
                        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator()
                        TextButton(onClick = ::finish) { Text(stringResource(R.string.scanner_close)) }
                    }
                    return@QrTheme
                }
                ScannerScreen(
                    cameraGranted = cameraGranted,
                    galleryError = galleryError,
                    scannerActive = ::scannerActive,
                    onRequestCamera = { permissionRequest.launch(Manifest.permission.CAMERA) },
                    onPickImage = ::pickImage,
                    onEnterManually = { if (scannerActive()) input = Input.Manual },
                    onResult = ::onCameraResult,
                    onClose = ::finish,
                )
                if (current == Input.Manual) {
                    ManualEntryDialog(
                        onDismiss = { input = Input.Scanner },
                        onResult = ::finishWithResult,
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        cameraGranted = hasCameraPermission()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        when (val current = input) {
            Input.Scanner -> Unit
            Input.Manual -> outState.putBoolean(MANUAL_ENTRY_OPEN, true)
            // A null image means the system picker has not returned yet.
            is Input.Gallery -> outState.putParcelable(GALLERY_IMAGE, current.image)
        }
        super.onSaveInstanceState(outState)
    }

    private fun scannerActive(): Boolean = input == Input.Scanner && !isFinishing

    private fun pickImage() {
        if (!scannerActive()) return
        input = Input.Gallery()
        galleryError = null
        try {
            galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (_: ActivityNotFoundException) {
            galleryError = getString(R.string.image_scan_failed)
            input = Input.Scanner
        }
    }

    private suspend fun scanImage(uri: Uri) {
        try {
            val raw = withContext(Dispatchers.IO) { decodeGalleryQr(uri) }
            if (raw != null) {
                finishWithResult(raw)
                return
            }
            galleryError = getString(R.string.no_qr_in_image)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: OutOfMemoryError) {
            // Even a bounded gallery image can exceed the remaining heap.
            galleryError = getString(R.string.image_scan_failed)
        } catch (_: Exception) {
            galleryError = getString(R.string.image_scan_failed)
        }
        input = Input.Scanner
    }

    internal fun onCameraResult(raw: String) {
        // A frame can arrive after a tap but before Compose disposes the preview.
        if (scannerActive() && lifecycle.currentState == Lifecycle.State.RESUMED && hasCameraPermission()) {
            finishWithResult(raw)
        }
    }

    private fun finishWithResult(raw: String) {
        if (isFinishing || isDestroyed || raw.isBlank()) return
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_RESULT, raw))
        finish()
    }

    private fun decodeGalleryQr(uri: Uri): String? {
        val bitmap = contentResolver.readQrImage(uri, MAX_GALLERY_DIMENSION)
        val width = bitmap.width
        val height = bitmap.height
        val pixels = try {
            IntArray(width * height).also { bitmap.getPixels(it, 0, width, 0, 0, width, height) }
        } finally {
            bitmap.recycle()
        }
        return decodeQrPixels(width, height, pixels)
    }

    companion object {
        const val EXTRA_RESULT = "qr_result"
        private const val MANUAL_ENTRY_OPEN = "manual_entry_open"
        private const val GALLERY_IMAGE = "gallery_image"
        private const val MAX_GALLERY_DIMENSION = 2048
    }
}

private fun Context.hasCameraPermission(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

@Composable
private fun ScannerScreen(
    cameraGranted: Boolean,
    galleryError: String?,
    scannerActive: () -> Boolean,
    onRequestCamera: () -> Unit,
    onPickImage: () -> Unit,
    onEnterManually: () -> Unit,
    onResult: (String) -> Unit,
    onClose: () -> Unit,
) {
    if (cameraGranted) {
        var cameraError by remember { mutableStateOf(false) }
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            if (scannerActive()) {
                CameraPreview(
                    scannerActive = scannerActive,
                    onResult = onResult,
                    onErrorChanged = { cameraError = it },
                )
            }
            Box(
                modifier =
                    Modifier.align(Alignment.Center)
                        .fillMaxWidth()
                        .padding(horizontal = 48.dp)
                        .widthIn(max = 300.dp)
                        .aspectRatio(1f)
                        .border(3.dp, Color.White, RoundedCornerShape(18.dp)),
            )
            TextButton(
                onClick = onClose,
                modifier =
                    Modifier.align(Alignment.TopStart)
                        .padding(start = 16.dp, top = 44.dp)
                        .background(Color.Black.copy(alpha = 0.48f), RoundedCornerShape(18.dp)),
            ) {
                Text(
                    text = stringResource(R.string.scanner_close),
                    color = Color.White,
                )
            }
            Surface(
                modifier =
                    Modifier.align(Alignment.BottomCenter)
                        .padding(24.dp)
                        .widthIn(max = 520.dp)
                        .fillMaxWidth(),
                color = Color.Black.copy(alpha = 0.56f),
                shape = RoundedCornerShape(24.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        stringResource(if (cameraError) R.string.camera_unavailable else R.string.point_at_qr),
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                    )
                    OutlinedButton(
                        onClick = onPickImage,
                        border = BorderStroke(1.dp, Color.White),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Text(stringResource(R.string.scan_from_gallery), color = Color.White)
                    }
                    OutlinedButton(
                        onClick = onEnterManually,
                        border = BorderStroke(1.dp, Color.White),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Text(stringResource(R.string.enter_content_manually), color = Color.White)
                    }
                    galleryError?.let {
                        Text(it, color = Color(0xFFFFB4AB), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    } else {
        Box(
            modifier =
                Modifier.fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                MaterialTheme.colorScheme.primaryContainer,
                                MaterialTheme.colorScheme.background,
                            ),
                        ),
                    ),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.padding(24.dp).widthIn(max = 480.dp).fillMaxWidth(),
                shape = RoundedCornerShape(32.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                shadowElevation = 8.dp,
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(52.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painterResource(R.drawable.ic_qr_code),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.camera_permission_title),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        stringResource(R.string.camera_permission_description),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = onRequestCamera,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Text(stringResource(R.string.allow_camera))
                    }
                    OutlinedButton(
                        onClick = onPickImage,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Text(stringResource(R.string.scan_from_gallery))
                    }
                    OutlinedButton(
                        onClick = onEnterManually,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Text(stringResource(R.string.enter_content_manually))
                    }
                    galleryError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.scanner_close))
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualEntryDialog(
    onDismiss: () -> Unit,
    onResult: (String) -> Unit,
) {
    var value by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.enter_content_manually)) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { if (it.length <= MAX_MANUAL_CONTENT_CHARS) value = it },
                label = { Text(stringResource(R.string.manual_content)) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                shape = RoundedCornerShape(18.dp),
            )
        },
        confirmButton = {
            TextButton(onClick = { onResult(value) }, enabled = value.isNotBlank()) {
                Text(stringResource(R.string.use_content))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
    )
}

@Composable
private fun CameraPreview(
    scannerActive: () -> Boolean,
    onResult: (String) -> Unit,
    onErrorChanged: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView =
        remember(context) {
            PreviewView(context).apply {
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }
        }
    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

    LaunchedEffect(previewView, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // Resume can precede recomposition after a permission change in Settings.
            if (!scannerActive() || !context.hasCameraPermission()) return@repeatOnLifecycle
            onErrorChanged(false)
            try {
                val provider = ProcessCameraProvider.awaitInstance(context)
                if (!scannerActive() || !context.hasCameraPermission()) return@repeatOnLifecycle
                val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                val analysis =
                    ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                val executor = Executors.newSingleThreadExecutor()
                try {
                    analysis.setAnalyzer(executor, QrAnalyzer { raw -> launch { onResult(raw) } })
                    provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                    awaitCancellation()
                } finally {
                    analysis.clearAnalyzer()
                    provider.unbind(preview, analysis)
                    executor.shutdown()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                onErrorChanged(true)
            }
        }
    }
}

private class QrAnalyzer(private val onResult: (String) -> Unit) : ImageAnalysis.Analyzer {
    private val found = AtomicBoolean(false)
    private val reader =
        MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                    DecodeHintType.CHARACTER_SET to "UTF-8",
                    DecodeHintType.TRY_HARDER to true,
                ),
            )
        }
    private var luminance = ByteArray(0)

    override fun analyze(image: ImageProxy) {
        if (found.get()) {
            image.close()
            return
        }
        try {
            val bytes = image.copyLuminance() ?: return
            val source =
                PlanarYUVLuminanceSource(
                    bytes,
                    image.width,
                    image.height,
                    0,
                    0,
                    image.width,
                    image.height,
                    false,
                )
            val result = reader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))
            if (result.text.isNotBlank() && found.compareAndSet(false, true)) onResult(result.text)
        } catch (_: ReaderException) {
            // No QR code in this frame.
        } finally {
            reader.reset()
            image.close()
        }
    }

    private fun ImageProxy.copyLuminance(): ByteArray? {
        val plane = planes.firstOrNull() ?: return null
        val imageWidth = this.width
        val imageHeight = this.height
        val required = imageWidth * imageHeight
        if (luminance.size != required) luminance = ByteArray(required)
        val buffer = plane.buffer
        for (row in 0 until imageHeight) {
            val rowStart = row * plane.rowStride
            for (column in 0 until imageWidth) {
                val sourceIndex = rowStart + column * plane.pixelStride
                if (sourceIndex >= buffer.limit()) return null
                luminance[row * imageWidth + column] = buffer[sourceIndex]
            }
        }
        return luminance
    }
}

private const val MAX_MANUAL_CONTENT_CHARS = 4096
