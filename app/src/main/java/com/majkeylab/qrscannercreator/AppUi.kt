package com.majkeylab.qrscannercreator

import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Shapes
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.util.Date

private enum class AppTab(@StringRes val label: Int, val icon: Int) {
    SCAN(R.string.scan, R.drawable.ic_qr_code),
    CREATE(R.string.create, R.drawable.ic_qr_add),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QrApp(
    scanResult: ScanResult?,
    clearedResult: ScanResult?,
    actionNotice: String?,
    actionError: String?,
    onScan: () -> Unit,
    onClear: () -> Unit,
    onUndoClear: () -> Unit,
    onUndoExpired: () -> Unit,
    onPerformAction: (ScanResult) -> Unit,
    onCopy: (String, Boolean) -> Unit,
    onShareText: (String) -> Unit,
    onShareImage: suspend (Bitmap) -> Unit,
) {
    QrTheme {
        var tab by retain { mutableStateOf(AppTab.SCAN) }
        var menuExpanded by remember { mutableStateOf(false) }
        var aboutVisible by remember { mutableStateOf(false) }

        val showingResult = tab == AppTab.SCAN && scanResult != null
        BackHandler(enabled = showingResult, onBack = onClear)

        val snackbar = remember { SnackbarHostState() }
        val clearedMessage = stringResource(R.string.result_cleared)
        val undoLabel = stringResource(R.string.undo)
        LaunchedEffect(clearedResult) {
            if (clearedResult == null) return@LaunchedEffect
            val choice = snackbar.showSnackbar(clearedMessage, undoLabel, duration = SnackbarDuration.Long)
            if (choice == SnackbarResult.ActionPerformed) {
                tab = AppTab.SCAN
                onUndoClear()
            } else {
                onUndoExpired()
            }
        }
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.safeDrawingPadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val keyboard = WindowInsets.isImeVisible
                if (!keyboard) {
                    Row(
                        modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth()
                            .padding(start = 20.dp, end = 8.dp).heightIn(min = 60.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val title = when {
                            showingResult -> R.string.scan_result
                            tab == AppTab.CREATE -> R.string.create_title
                            else -> R.string.app_name
                        }
                        Text(
                            stringResource(title),
                            modifier = Modifier.weight(1f).semantics { heading() },
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(
                                    painterResource(R.drawable.ic_more_vert),
                                    contentDescription = stringResource(R.string.more_options),
                                )
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.about)) },
                                    onClick = {
                                        menuExpanded = false
                                        aboutVisible = true
                                    },
                                )
                            }
                        }
                    }
                }
                val panel = Modifier.weight(1f).widthIn(max = 680.dp).fillMaxWidth()
                when (tab) {
                    AppTab.SCAN -> key(scanResult) {
                        ScanScreen(
                            result = scanResult,
                            actionNotice = actionNotice,
                            actionError = actionError,
                            onScan = onScan,
                            onClear = onClear,
                            onPerformAction = onPerformAction,
                            onCopy = onCopy,
                            onShare = onShareText,
                            onShareImage = onShareImage,
                            modifier = panel,
                        )
                    }
                    AppTab.CREATE -> CreatorScreen(
                        onShareImage = onShareImage,
                        contentPadding = PaddingValues(0.dp),
                        modifier = panel,
                    )
                }
                SnackbarHost(snackbar, Modifier.widthIn(max = 680.dp))
                if (!keyboard) {
                    NavigationBar(
                        windowInsets = WindowInsets(0, 0, 0, 0),
                        modifier = Modifier.widthIn(max = 680.dp),
                    ) {
                        AppTab.entries.forEach { option ->
                            NavigationBarItem(
                                selected = tab == option,
                                onClick = { tab = option },
                                icon = { Icon(painterResource(option.icon), contentDescription = null) },
                                label = { Text(stringResource(option.label)) },
                            )
                        }
                    }
                }
            }
        }

        if (aboutVisible) AboutDialog(onDismiss = { aboutVisible = false })
    }
}

@Composable
private fun ScanScreen(
    result: ScanResult?,
    actionNotice: String?,
    actionError: String?,
    onScan: () -> Unit,
    onClear: () -> Unit,
    onPerformAction: (ScanResult) -> Unit,
    onCopy: (String, Boolean) -> Unit,
    onShare: (String) -> Unit,
    onShareImage: suspend (Bitmap) -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (result == null) {
            ScanHero(onScan)
        } else {
            ResultPanel(
                result = result,
                onPrimary = { onPerformAction(result) },
                onCopy = onCopy,
                onShare = { onShare(result.raw) },
                onShareImage = onShareImage,
                actionNotice = actionNotice,
                actionError = actionError,
            )
            HorizontalDivider()
            OutlinedButton(
                onClick = onScan,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Icon(painterResource(R.drawable.ic_qr_code), contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.scan_again))
            }
            TextButton(onClick = onClear, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.clear_result))
            }
            MonetizationBanner()
        }
    }
}

@Composable
private fun ScanHero(onScan: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            stringResource(R.string.scan_title),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            stringResource(R.string.scan_description),
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.78f),
            style = MaterialTheme.typography.bodyMedium,
        )
        Button(
            onClick = onScan,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            shape = RoundedCornerShape(18.dp),
        ) {
            Text(stringResource(R.string.scan_button), fontWeight = FontWeight.SemiBold)
        }
        Text(
            stringResource(R.string.scan_privacy),
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun ResultPanel(
    result: ScanResult,
    onPrimary: () -> Unit,
    onCopy: (String, Boolean) -> Unit,
    onShare: () -> Unit,
    onShareImage: suspend (Bitmap) -> Unit,
    actionNotice: String?,
    actionError: String?,
) {
    val presentation = rememberQrPresentation(R.string.back_to_result, onShareImage)
    var confirmShare by remember { mutableStateOf(false) }
    val hasPassword = result is ScanResult.Wifi && result.password.isNotEmpty()
    val destination = when (result) {
        is ScanResult.Web -> result.host
        is ScanResult.Wifi -> result.ssid
        else -> null
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            result.title(),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        if (destination != null) {
            Text(
                destination,
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
        }
        // Keep the full URL visible before the user decides whether to open it.
        ExpandableText(result.summary(), collapsedLines = if (result is ScanResult.Web) Int.MAX_VALUE else 5)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = onPrimary,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) {
            val manualWifi = result is ScanResult.Wifi &&
                (result.encryption == WifiEncryption.WEP || result.encryption == WifiEncryption.UNKNOWN)
            Text(stringResource(if (manualWifi) R.string.open_wifi_settings else result.action.label()))
        }
        if (result.action != ScanAction.COPY) {
            val (label, value) = when (result) {
                is ScanResult.Wifi -> R.string.copy_network to result.ssid
                is ScanResult.Web -> R.string.copy_link to result.url
                is ScanResult.Phone -> R.string.copy_number to result.number
                is ScanResult.Email -> R.string.copy_email to result.address
                is ScanResult.Sms -> R.string.copy_number to result.number
                is ScanResult.Geo -> R.string.copy_coordinates to result.summary()
                else -> R.string.copy_content to result.raw
            }
            OutlinedButton(onClick = { onCopy(value, false) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(label))
            }
        }
        if (result is ScanResult.Wifi && hasPassword) {
            OutlinedButton(onClick = { onCopy(result.password, true) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.copy_password))
            }
        }
        actionNotice?.let { StatusText(it, isError = false) }
        actionError?.let { StatusText(it, isError = true) }
        if (hasPassword) {
            Text(
                stringResource(R.string.wifi_code_notice),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedButton(
            onClick = { presentation.generate(QrDraft.Scanned(result.raw)) },
            enabled = !presentation.busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Icon(painterResource(R.drawable.ic_qr_code), contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text(stringResource(if (presentation.busy) R.string.preparing_qr else R.string.show_qr))
        }
        presentation.generationError?.let { StatusText(stringResource(it), isError = true) }
        TextButton(
            onClick = { if (hasPassword) confirmShare = true else onShare() },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.share_qr_content))
        }
    }
    if (confirmShare) {
        AlertDialog(
            onDismissRequest = { confirmShare = false },
            title = { Text(stringResource(R.string.share_wifi_title)) },
            text = { Text(stringResource(R.string.share_wifi_warning)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmShare = false
                        onShare()
                    },
                ) { Text(stringResource(R.string.share)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmShare = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
}

@Composable
internal fun ExpandableText(text: String, collapsedLines: Int, textAlign: TextAlign? = null) {
    var expanded by remember(text) { mutableStateOf(false) }
    var canExpand by remember(text) { mutableStateOf(false) }
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyLarge,
        textAlign = textAlign,
        maxLines = if (expanded) Int.MAX_VALUE else collapsedLines,
        overflow = if (expanded) TextOverflow.Clip else TextOverflow.Ellipsis,
        onTextLayout = { if (!expanded) canExpand = it.didOverflowHeight },
    )
    if (canExpand) {
        TextButton(onClick = { expanded = !expanded }) {
            Text(stringResource(if (expanded) R.string.show_less else R.string.show_more))
        }
    }
}

@Composable
private fun StatusText(text: String, isError: Boolean) {
    Surface(
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(16.dp),
        color =
            if (isError) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.9f)
            } else {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f)
            },
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            color =
                if (isError) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun ScanResult.title(): String =
    stringResource(
        when (this) {
            is ScanResult.Web -> R.string.type_website
            is ScanResult.Wifi -> R.string.type_wifi
            is ScanResult.Contact -> R.string.type_contact
            is ScanResult.Phone -> R.string.type_phone
            is ScanResult.Email -> R.string.type_email
            is ScanResult.Sms -> R.string.type_sms
            is ScanResult.Geo -> R.string.type_location
            is ScanResult.Event -> R.string.type_event
            is ScanResult.Text -> R.string.type_text
        },
    )

@Composable
internal fun ScanResult.summary(includeTitle: Boolean = true): String {
    fun lines(title: String, vararg details: String): String =
        listOfNotNull(title.takeIf { includeTitle }, *details).filter(String::isNotEmpty).joinToString("\n")

    return when (this) {
        is ScanResult.Web -> url
        is ScanResult.Wifi -> {
            val security = when (encryption) {
                WifiEncryption.OPEN -> stringResource(R.string.open_network)
                WifiEncryption.WPA -> stringResource(R.string.wpa_network)
                WifiEncryption.WPA3 -> "WPA3"
                WifiEncryption.WEP -> "WEP"
                WifiEncryption.UNKNOWN -> stringResource(R.string.unknown_security)
            }
            if (hidden) "$security · ${stringResource(R.string.hidden_network)}" else security
        }
        is ScanResult.Contact -> lines(name, phone, email, organization)
        is ScanResult.Phone -> lines(number)
        is ScanResult.Email -> lines(
            address,
            if (subject.isEmpty()) "" else "${stringResource(R.string.email_subject)}: $subject",
            if (body.isEmpty()) "" else "${stringResource(R.string.message)}: $body",
        )
        is ScanResult.Sms -> lines(number, message)
        is ScanResult.Geo -> lines("$latitude, $longitude")
        is ScanResult.Event -> {
            val format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            val interval = "${format.format(Date(startMillis))} – ${format.format(Date(endMillis))}"
            lines(title, interval, location, description)
        }
        is ScanResult.Text -> raw.ifBlank { stringResource(R.string.no_content) }
    }
}

@StringRes
private fun ScanAction.label(): Int =
    when (this) {
        ScanAction.OPEN_WEB -> R.string.open_link
        ScanAction.CONNECT_WIFI -> R.string.connect_wifi
        ScanAction.ADD_CONTACT -> R.string.add_contact
        ScanAction.DIAL -> R.string.call
        ScanAction.EMAIL -> R.string.write_email
        ScanAction.SMS -> R.string.write_sms
        ScanAction.MAPS -> R.string.open_map
        ScanAction.ADD_EVENT -> R.string.add_event
        ScanAction.COPY -> R.string.copy
    }

@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.about)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.about_description))
                Text(
                    stringResource(R.string.version, BuildConfig.VERSION_NAME),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                PremiumPanel()
                AboutLink(R.string.privacy_policy) { uriHandler.openUri(PRIVACY_URL) }
                AboutLink(R.string.terms_and_policies) { uriHandler.openUri(TERMS_URL) }
                PrivacyOptionsLink()
                AboutLink(R.string.third_party_notices) { uriHandler.openUri(NOTICES_URL) }
                AboutLink(R.string.source_code) {
                    uriHandler.openUri(
                        if (BuildConfig.ENABLE_DONATIONS) SOURCE_URL else "$SOURCE_URL/tree/main/app/src/main",
                    )
                }
                if (BuildConfig.ENABLE_DONATIONS) {
                    Button(
                        onClick = { uriHandler.openUri(SUPPORT_URL) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        border = BorderStroke(1.dp, Color(0xFF111111)),
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFFFDD00),
                                contentColor = Color(0xFF111111),
                            ),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_coffee),
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.size(10.dp))
                        Text(stringResource(R.string.support_coffee))
                    }
                    Text(
                        stringResource(R.string.support_coffee_note),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        shape = RoundedCornerShape(30.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
    )
}

@Composable
private fun AboutLink(@StringRes label: Int, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(label), modifier = Modifier.fillMaxWidth())
    }
}

@Composable
internal fun QrTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors =
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dark -> dynamicDarkColorScheme(context)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context)
            dark ->
                darkColorScheme(
                    primary = Color(0xFFB8C4FF),
                    onPrimary = Color(0xFF16265F),
                    primaryContainer = Color(0xFF303F78),
                    tertiaryContainer = Color(0xFF324B4B),
                    background = Color(0xFF111318),
                    surface = Color(0xFF181A20),
                    surfaceVariant = Color(0xFF292B32),
                )
            else ->
                lightColorScheme(
                    primary = Color(0xFF3857A6),
                    onPrimary = Color.White,
                    primaryContainer = Color(0xFFDDE4FF),
                    tertiary = Color(0xFF3F6361),
                    tertiaryContainer = Color(0xFFC1E8E4),
                    background = Color(0xFFFFFBFF),
                    surface = Color(0xFFFFFBFF),
                    surfaceVariant = Color(0xFFE8E8F0),
                )
        }
    val shapes =
        Shapes(
            extraSmall = RoundedCornerShape(8.dp),
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(26.dp),
            extraLarge = RoundedCornerShape(32.dp),
        )
    val typography =
        Typography(
            headlineLarge =
                MaterialTheme.typography.headlineLarge.copy(
                    fontSize = 32.sp,
                    lineHeight = 36.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.6).sp,
                ),
            headlineMedium =
                MaterialTheme.typography.headlineMedium.copy(
                    fontSize = 29.sp,
                    lineHeight = 34.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp,
                ),
            titleLarge = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        )
    MaterialTheme(
        colorScheme = colors,
        shapes = shapes,
        typography = typography,
        content = content,
    )
}

private const val SOURCE_URL = "https://github.com/Majkey25/QR-Code-Scanner-Creator"
private const val POLICY_BASE_URL = "https://majkey25.github.io/QR-Code-Scanner-Creator"
internal val PRIVACY_URL =
    if (BuildConfig.ENABLE_DONATIONS) "$POLICY_BASE_URL/privacy.html" else "$POLICY_BASE_URL/play.html#privacy"
internal val TERMS_URL =
    if (BuildConfig.ENABLE_DONATIONS) "$POLICY_BASE_URL/terms.html" else "$POLICY_BASE_URL/play.html#terms"
internal val NOTICES_URL =
    if (BuildConfig.ENABLE_DONATIONS) "$SOURCE_URL/blob/main/THIRD_PARTY_NOTICES.md" else "$POLICY_BASE_URL/play.html#notices"
private const val SUPPORT_URL = "https://www.buymeacoffee.com/majkey"
