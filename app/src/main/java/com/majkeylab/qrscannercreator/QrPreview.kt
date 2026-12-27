package com.majkeylab.qrscannercreator

import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class QrPreview(val image: Bitmap, val content: ScanResult)

internal class QrPresentation(
    private val lifecycle: Lifecycle,
    private val scope: CoroutineScope,
    private val preview: MutableState<QrPreview?>,
) {
    private var pending by mutableStateOf<Job?>(null)
    val busy get() = pending != null
    var error by mutableStateOf<Int?>(null)
        private set
    val generationError get() = if (preview.value == null) error else null
    private var plainAttempt by mutableStateOf(false)
    val canTryPlain get() = !plainAttempt && when (generationError) {
        R.string.invalid_qr_color, R.string.invalid_qr_contrast, R.string.unreadable_qr, R.string.qr_too_long -> true
        else -> false
    }

    fun reset() {
        cancel()
        preview.value = null
        error = null
    }

    fun cancel() {
        pending?.cancel()
    }

    fun generate(draft: QrDraft, style: QrStyle = QrStyle.Plain, logo: Bitmap? = null) {
        if (preview.value != null) return
        runAction {
            plainAttempt = style == QrStyle.Plain && logo == null
            preview.value = withContext(Dispatchers.Default) {
                val payload = draft.payload().getOrThrow()
                QrPreview(QrRenderer.verifiedBitmap(payload, style, logo), parseScanResult(payload))
            }
        }
    }

    fun share(code: QrPreview, onShare: suspend (Bitmap) -> Unit) {
        if (preview.value === code) runAction { onShare(code.image) }
    }

    private fun runAction(action: suspend () -> Unit) {
        if (busy || lifecycle.currentState != Lifecycle.State.RESUMED) return
        // Claim the action before another tap can arrive in the same frame.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            ensureActive()
            pending = coroutineContext.job
            error = null
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: QrInputError) {
                ensureActive()
                error = failure.messageId
            } catch (_: OutOfMemoryError) {
                ensureActive()
                error = R.string.share_image_failed
            } catch (_: Exception) {
                ensureActive()
                error = R.string.share_image_failed
            } finally {
                pending = null
            }
        }
    }
}

@Composable
internal fun rememberQrPresentation(
    @StringRes returnLabel: Int,
    onShare: suspend (Bitmap) -> Unit,
): QrPresentation {
    // Only the completed preview survives rotation. Never retain a job, Activity or callback.
    val preview = retain { mutableStateOf<QrPreview?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val presentation = remember(lifecycle, scope) { QrPresentation(lifecycle, scope, preview) }
    DisposableEffect(presentation) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) presentation.cancel()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            presentation.cancel()
        }
    }
    preview.value?.let { code ->
        QrPreviewDialog(code, presentation, returnLabel) { presentation.share(code, onShare) }
    }
    return presentation
}

@Composable
private fun QrPreviewDialog(
    code: QrPreview,
    presentation: QrPresentation,
    @StringRes returnLabel: Int,
    onShare: () -> Unit,
) {
    var expanded by remember(code) { mutableStateOf(false) }
    val bitmap = remember(code) { code.image.asImageBitmap() }
    val toggle = stringResource(if (expanded) R.string.exit_full_screen else R.string.full_screen)
    val image: @Composable (Modifier) -> Unit = { modifier ->
        Image(
            bitmap = bitmap,
            contentDescription = stringResource(R.string.qr_preview),
            modifier = modifier.clickable(onClickLabel = toggle, role = Role.Button) { expanded = !expanded },
            filterQuality = FilterQuality.None,
        )
    }
    val actions: @Composable () -> Unit = {
        val content = code.content
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val label = when (content) {
                is ScanResult.Wifi -> content.ssid
                is ScanResult.Web -> content.host
                is ScanResult.Contact -> content.name
                is ScanResult.Event -> content.title
                is ScanResult.Phone -> content.number
                is ScanResult.Sms -> content.number
                is ScanResult.Email -> content.address
                is ScanResult.Geo -> "${content.latitude}, ${content.longitude}"
                is ScanResult.Text -> stringResource(R.string.preview)
            }
            Text(
                label.ifBlank { stringResource(R.string.preview) },
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.fillMaxWidth().semantics { heading() },
                textAlign = TextAlign.Center,
            )
            val details = content.summary(includeTitle = false)
            if (details.isNotEmpty()) {
                ExpandableText(details, collapsedLines = 3, textAlign = TextAlign.Center)
            }
            Text(
                stringResource(R.string.checked_qr, code.image.width, code.image.height),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
            if (content is ScanResult.Wifi && content.password.isNotEmpty()) {
                Text(
                    stringResource(R.string.wifi_code_notice),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
            }
            Button(
                onClick = onShare,
                enabled = !presentation.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Text(stringResource(R.string.share_qr_code))
            }
            presentation.error?.let { message ->
                Text(
                    stringResource(message),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                TextButton(onClick = { expanded = true }) { Text(stringResource(R.string.full_screen)) }
                TextButton(onClick = presentation::reset) { Text(stringResource(returnLabel)) }
            }
        }
    }

    Dialog(
        onDismissRequest = { if (expanded) expanded = false else presentation.reset() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val background = if (expanded) Color.White else MaterialTheme.colorScheme.surface
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        if (window != null) {
            if (expanded) {
                DisposableEffect(window) {
                    val keepOn = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                    val alreadyOn = window.attributes.flags and keepOn != 0
                    val brightness = window.attributes.screenBrightness
                    window.addFlags(keepOn)
                    window.attributes = window.attributes.apply { screenBrightness = 1f }
                    onDispose {
                        if (!alreadyOn) window.clearFlags(keepOn)
                        window.attributes = window.attributes.apply { screenBrightness = brightness }
                    }
                }
            }
            SideEffect {
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                val lightBackground = background.luminance() > 0.5f
                bars.isAppearanceLightStatusBars = lightBackground
                bars.isAppearanceLightNavigationBars = lightBackground
            }
        }
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().background(background).safeDrawingPadding(),
            contentAlignment = Alignment.Center,
        ) {
            if (expanded) {
                // Reserve the close target on the longer axis, outside the code and its quiet zone.
                val space = if (maxHeight >= maxWidth) {
                    Modifier.padding(vertical = 48.dp)
                } else {
                    Modifier.padding(horizontal = 48.dp)
                }
                image(Modifier.fillMaxSize().then(space))
                IconButton(onClick = { expanded = false }, modifier = Modifier.align(Alignment.TopEnd)) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = toggle, tint = Color.Black)
                }
            } else if (maxWidth >= 560.dp && maxWidth > maxHeight) {
                Row(
                    modifier = Modifier.widthIn(max = 920.dp).fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    image(Modifier.weight(1f).fillMaxHeight())
                    Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { actions() }
                }
            } else {
                val edge = minOf(maxWidth - 40.dp, maxHeight * 0.53f, 440.dp).coerceAtLeast(180.dp)
                Column(
                    modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()
                        .verticalScroll(rememberScrollState()).padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    image(Modifier.size(edge))
                    actions()
                }
            }
        }
    }
}
