package com.majkeylab.qrscannercreator

import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Bitmap
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private enum class CreatorType(@StringRes val label: Int) {
    TEXT(R.string.type_text),
    WEBSITE(R.string.type_website),
    WIFI(R.string.type_wifi),
    CONTACT(R.string.type_contact),
    EMAIL(R.string.type_email),
    PHONE(R.string.type_phone),
    SMS(R.string.type_sms),
    LOCATION(R.string.type_location),
    EVENT(R.string.type_event),
}

private data class CreatorForm(
    val type: CreatorType = CreatorType.TEXT,
    val text: String = "",
    val website: String = "",
    val ssid: String = "",
    val wifiPassword: String = "",
    val wifiSecurity: WifiSecurity = WifiSecurity.WPA,
    val wifiHidden: Boolean = false,
    val contactName: String = "",
    val contactPhone: String = "",
    val contactEmail: String = "",
    val contactOrganization: String = "",
    val emailAddress: String = "",
    val emailSubject: String = "",
    val emailBody: String = "",
    val smsBody: String = "",
    val smsNumber: String = "",
    val phone: String = "",
    val latitude: String = "",
    val longitude: String = "",
    val eventTitle: String = "",
    val eventStart: LocalDateTime,
    val eventEnd: LocalDateTime,
    val eventLocation: String = "",
    val eventDescription: String = "",
    val foreground: String = "#0B57F0",
    val finder: String = "#111111",
    val background: String = "#FFFFFF",
    val moduleShape: ModuleShape = ModuleShape.ROUNDED,
    val finderShape: ModuleShape = ModuleShape.SQUARE,
    val logo: Bitmap? = null,
)

@Composable
fun CreatorScreen(
    onShareImage: suspend (Bitmap) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier,
) {
    val focusManager = LocalFocusManager.current
    // Keep private fields across recreation without writing them to saved instance state.
    var form by retain {
        val start = LocalDateTime.now().withMinute(0).withSecond(0).withNano(0).plusHours(1)
        mutableStateOf(CreatorForm(eventStart = start, eventEnd = start.plusHours(1)))
    }
    var appearanceExpanded by retain { mutableStateOf(false) }
    val presentation = rememberQrPresentation(R.string.edit_qr, onShareImage)

    fun update(next: CreatorForm) {
        presentation.reset()
        form = next
    }

    val resolver = LocalContext.current.applicationContext.contentResolver
    val phone = rememberCreatorPicker(resolver::readPhone) {
        update(form.copy(contactName = it.name, contactPhone = it.number))
    }
    val logo = rememberCreatorPicker(resolver::readLogo) { update(form.copy(logo = it)) }
    val phoneLauncher =
        rememberLauncherForActivityResult(remember { ActivityResultContracts.StartActivityForResult() }) {
            phone.receive(it.data?.data, cancelled = it.resultCode != Activity.RESULT_OK)
        }
    val logoLauncher =
        rememberLauncherForActivityResult(remember { ActivityResultContracts.PickVisualMedia() }) {
            logo.receive(it)
        }

    fun edit(next: CreatorForm) {
        if (next.type != form.type || next.contactName != form.contactName || next.contactPhone != form.contactPhone) {
            phone.cancel()
        }
        if (next.logo !== form.logo) logo.cancel()
        update(next)
    }

    fun canGenerate() = !presentation.busy && !phone.busy && !logo.busy

    fun generate(plain: Boolean = false) {
        if (!canGenerate()) return
        focusManager.clearFocus()
        val style = if (plain) {
            QrStyle.Plain
        } else {
            QrStyle(form.foreground, form.finder, form.background, form.moduleShape, form.finderShape)
        }
        presentation.generate(form.toDraft(), style, if (plain) null else form.logo)
    }

    val list = rememberLazyListState()
    val error = presentation.generationError
    LaunchedEffect(error) {
        if (error != null) list.scrollToItem(2)
    }
    LazyColumn(
        state = list,
        modifier = modifier,
        contentPadding = PaddingValues(
            start = 20.dp,
            top = contentPadding.calculateTopPadding() + 8.dp,
            end = 20.dp,
            bottom = contentPadding.calculateBottomPadding() + 20.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(R.string.content_type),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                CreatorTypePicker(form.type) { option ->
                    if (form.type != option) {
                        focusManager.clearFocus()
                        edit(form.copy(type = option))
                    }
                }
                CreatorFields(
                    form = form,
                    onChange = ::edit,
                    phonePicker = phone,
                    onPickPhone = {
                        phone.launch {
                            phoneLauncher.launch(
                                Intent(Intent.ACTION_PICK).apply {
                                    type = ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE
                                },
                            )
                        }
                    },
                )
            }
        }
        item {
            AppearanceFields(
                form = form,
                expanded = appearanceExpanded,
                onExpandedChange = { appearanceExpanded = it },
                onChange = ::edit,
                logoPicker = logo,
                onPickLogo = {
                    logo.launch {
                        logoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                },
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { generate() },
                    enabled = canGenerate(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    if (presentation.busy) {
                        CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp).size(18.dp), strokeWidth = 2.dp)
                    }
                    Text(stringResource(R.string.generate_qr), fontWeight = FontWeight.SemiBold)
                }
                if (error != null) {
                    val styledLimit = error == R.string.qr_too_long && presentation.canTryPlain
                    Text(
                        stringResource(if (styledLimit) R.string.qr_style_too_long else error),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error,
                    )
                    if (presentation.canTryPlain) {
                        OutlinedButton(
                            onClick = { generate(plain = true) },
                            enabled = canGenerate(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.use_plain_qr))
                        }
                    }
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(top = 24.dp)) {
                androidx.compose.material3.HorizontalDivider(Modifier.padding(bottom = 16.dp))
                MonetizationBanner()
            }
        }
    }
}

@Composable
private fun CreatorTypePicker(selected: CreatorType, onSelect: (CreatorType) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth.value / (94 * LocalDensity.current.fontScale)).toInt().coerceIn(1, 3)
        FlowRow(
            maxItemsInEachRow = columns,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CreatorType.entries.forEach { option ->
                FilterChip(
                    selected = selected == option,
                    onClick = { onSelect(option) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    label = {
                        Text(
                            stringResource(option.label),
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun PickerStatus(picker: CreatorPicker<*>, @StringRes failure: Int) {
    val request = picker.pending
    if (request != null) {
        TextButton(onClick = { if (picker.pending === request) picker.cancel() }) {
            CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp).size(18.dp), strokeWidth = 2.dp)
            Text(stringResource(android.R.string.cancel))
        }
    } else if (picker.failed) {
        Text(stringResource(failure), color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun CreatorFields(
    form: CreatorForm,
    onChange: (CreatorForm) -> Unit,
    phonePicker: CreatorPicker<PickedPhone>,
    onPickPhone: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (form.type) {
            CreatorType.TEXT ->
                QrField(
                    value = form.text,
                    label = R.string.text,
                    onValueChange = { onChange(form.copy(text = it)) },
                    singleLine = false,
                )
            CreatorType.WEBSITE ->
                QrField(
                    value = form.website,
                    label = R.string.website,
                    onValueChange = { onChange(form.copy(website = it)) },
                    keyboardType = KeyboardType.Uri,
                )
            CreatorType.WIFI -> {
                QrField(
                    value = form.ssid,
                    label = R.string.network_name,
                    onValueChange = { onChange(form.copy(ssid = it)) },
                )
                if (form.wifiSecurity == WifiSecurity.WPA) {
                    OutlinedTextField(
                        value = form.wifiPassword,
                        onValueChange = { onChange(form.copy(wifiPassword = it)) },
                        label = { Text(stringResource(R.string.password)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        shape = RoundedCornerShape(18.dp),
                    )
                }
                Text(stringResource(R.string.security), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = form.wifiSecurity == WifiSecurity.WPA,
                        onClick = { onChange(form.copy(wifiSecurity = WifiSecurity.WPA)) },
                        label = { Text(stringResource(R.string.wpa_network)) },
                        shape = RoundedCornerShape(14.dp),
                    )
                    FilterChip(
                        selected = form.wifiSecurity == WifiSecurity.OPEN,
                        onClick = { onChange(form.copy(wifiSecurity = WifiSecurity.OPEN)) },
                        label = { Text(stringResource(R.string.open_network)) },
                        shape = RoundedCornerShape(14.dp),
                    )
                }
                Row(
                    modifier =
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .toggleable(
                                value = form.wifiHidden,
                                role = Role.Switch,
                                onValueChange = { onChange(form.copy(wifiHidden = it)) },
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(stringResource(R.string.hidden_network), modifier = Modifier.weight(1f))
                    Switch(
                        checked = form.wifiHidden,
                        onCheckedChange = null,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                }
            }
            CreatorType.CONTACT -> {
                QrField(
                    value = form.contactName,
                    label = R.string.name,
                    onValueChange = { onChange(form.copy(contactName = it)) },
                )
                QrField(
                    value = form.contactPhone,
                    label = R.string.phone_number,
                    onValueChange = { onChange(form.copy(contactPhone = it)) },
                    keyboardType = KeyboardType.Phone,
                )
                QrField(
                    value = form.contactEmail,
                    label = R.string.email_address,
                    onValueChange = { onChange(form.copy(contactEmail = it)) },
                    keyboardType = KeyboardType.Email,
                )
                QrField(
                    value = form.contactOrganization,
                    label = R.string.organization,
                    onValueChange = { onChange(form.copy(contactOrganization = it)) },
                )
                OutlinedButton(onClick = onPickPhone, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.pick_phone_contact))
                }
                PickerStatus(phonePicker, R.string.contact_pick_failed)
            }
            CreatorType.EMAIL -> {
                QrField(
                    value = form.emailAddress,
                    label = R.string.email_address,
                    onValueChange = { onChange(form.copy(emailAddress = it)) },
                    keyboardType = KeyboardType.Email,
                )
                QrField(
                    value = form.emailSubject,
                    label = R.string.email_subject,
                    onValueChange = { onChange(form.copy(emailSubject = it)) },
                )
                QrField(
                    value = form.emailBody,
                    label = R.string.message,
                    onValueChange = { onChange(form.copy(emailBody = it)) },
                    singleLine = false,
                )
            }
            CreatorType.PHONE ->
                QrField(
                    value = form.phone,
                    label = R.string.phone_number,
                    onValueChange = { onChange(form.copy(phone = it)) },
                    keyboardType = KeyboardType.Phone,
                )
            CreatorType.SMS -> {
                QrField(
                    value = form.smsNumber,
                    label = R.string.phone_number,
                    onValueChange = { onChange(form.copy(smsNumber = it)) },
                    keyboardType = KeyboardType.Phone,
                )
                QrField(
                    value = form.smsBody,
                    label = R.string.message,
                    onValueChange = { onChange(form.copy(smsBody = it)) },
                    singleLine = false,
                )
            }
            CreatorType.LOCATION -> {
                QrField(
                    value = form.latitude,
                    label = R.string.latitude,
                    onValueChange = { onChange(form.copy(latitude = it)) },
                    keyboardType = KeyboardType.Decimal,
                )
                QrField(
                    value = form.longitude,
                    label = R.string.longitude,
                    onValueChange = { onChange(form.copy(longitude = it)) },
                    keyboardType = KeyboardType.Decimal,
                )
            }
            CreatorType.EVENT -> {
                QrField(
                    value = form.eventTitle,
                    label = R.string.event_title,
                    onValueChange = { onChange(form.copy(eventTitle = it)) },
                )
                DateTimeButton(R.string.starts, form.eventStart) { onChange(form.copy(eventStart = it)) }
                DateTimeButton(R.string.ends, form.eventEnd) { onChange(form.copy(eventEnd = it)) }
                QrField(
                    value = form.eventLocation,
                    label = R.string.event_location,
                    onValueChange = { onChange(form.copy(eventLocation = it)) },
                )
                QrField(
                    value = form.eventDescription,
                    label = R.string.event_description,
                    onValueChange = { onChange(form.copy(eventDescription = it)) },
                    singleLine = false,
                )
            }
        }
    }
}

@Composable
private fun AppearanceFields(
    form: CreatorForm,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onChange: (CreatorForm) -> Unit,
    logoPicker: CreatorPicker<Bitmap>,
    onPickLogo: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(
            onClick = { onExpandedChange(!expanded) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            Text(stringResource(if (expanded) R.string.hide_appearance else R.string.show_appearance))
        }
        if (expanded) {
            ColorSwatches(
                selected = form.foreground,
                onSelected = { onChange(form.copy(foreground = it)) },
            )
            QrField(
                value = form.foreground,
                label = R.string.foreground_color,
                onValueChange = { onChange(form.copy(foreground = it.uppercase())) },
            )
            QrField(
                value = form.finder,
                label = R.string.finder_color,
                onValueChange = { onChange(form.copy(finder = it.uppercase())) },
            )
            QrField(
                value = form.background,
                label = R.string.background_color,
                onValueChange = { onChange(form.copy(background = it.uppercase())) },
            )
            ShapePicker(
                label = R.string.module_style,
                selected = form.moduleShape,
                onSelected = { onChange(form.copy(moduleShape = it)) },
            )
            ShapePicker(
                label = R.string.corner_style,
                selected = form.finderShape,
                onSelected = { onChange(form.copy(finderShape = it)) },
            )
            Text(stringResource(R.string.logo), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPickLogo, modifier = Modifier.weight(1f)) {
                    Text(stringResource(if (form.logo != null) R.string.logo_selected else R.string.choose_logo))
                }
                if (form.logo != null) {
                    TextButton(onClick = { onChange(form.copy(logo = null)) }) {
                        Text(stringResource(R.string.remove_logo))
                    }
                }
            }
            PickerStatus(logoPicker, R.string.pick_image_failed)
        }
    }
}

@Composable
private fun ColorSwatches(
    selected: String,
    onSelected: (String) -> Unit,
) {
    Text(stringResource(R.string.quick_colors), style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        PRESET_COLORS.forEach { value ->
            Surface(
                modifier =
                    Modifier.size(48.dp)
                        .semantics {
                            contentDescription = value
                            role = Role.Button
                            this.selected = value.equals(selected, ignoreCase = true)
                        }
                        .clickable { onSelected(value) }
                        .padding(4.dp),
                shape = CircleShape,
                color = value.toComposeColor(),
                border =
                    BorderStroke(
                        if (value.equals(selected, ignoreCase = true)) 3.dp else 1.dp,
                        if (value.equals(selected, ignoreCase = true)) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                    ),
            ) {}
        }
    }
}

@Composable
private fun ShapePicker(
    @StringRes label: Int,
    selected: ModuleShape,
    onSelected: (ModuleShape) -> Unit,
) {
    Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ModuleShape.entries.forEach { shape ->
            FilterChip(
                selected = selected == shape,
                onClick = { onSelected(shape) },
                shape = RoundedCornerShape(14.dp),
                label = {
                    Text(
                        stringResource(
                            when (shape) {
                                ModuleShape.SQUARE -> R.string.square
                                ModuleShape.ROUNDED -> R.string.rounded
                                ModuleShape.DOTS -> R.string.dots
                            },
                        ),
                    )
                },
            )
        }
    }
}

@Composable
private fun QrField(
    value: String,
    @StringRes label: Int,
    onValueChange: (String) -> Unit,
    singleLine: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(stringResource(label)) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        maxLines = if (singleLine) 1 else 7,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        shape = RoundedCornerShape(18.dp),
    )
}

@Composable
private fun DateTimeButton(
    @StringRes label: Int,
    value: LocalDateTime,
    onChange: (LocalDateTime) -> Unit,
) {
    val context = LocalContext.current
    OutlinedButton(
        onClick = {
            DatePickerDialog(
                context,
                { _, year, month, day ->
                    TimePickerDialog(
                        context,
                        { _, hour, minute -> onChange(LocalDateTime.of(year, month + 1, day, hour, minute)) },
                        value.hour,
                        value.minute,
                        true,
                    ).show()
                },
                value.year,
                value.monthValue - 1,
                value.dayOfMonth,
            ).show()
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = RoundedCornerShape(16.dp),
    ) {
        Text("${stringResource(label)}: ${value.format(DISPLAY_DATE_TIME)}")
    }
}

private fun CreatorForm.toDraft(): QrDraft =
    when (type) {
        CreatorType.TEXT -> QrDraft.Text(text)
        CreatorType.WEBSITE -> QrDraft.Website(website)
        CreatorType.WIFI -> QrDraft.Wifi(ssid, wifiPassword, wifiSecurity, wifiHidden)
        CreatorType.CONTACT -> QrDraft.Contact(contactName, contactPhone, contactEmail, contactOrganization)
        CreatorType.EMAIL -> QrDraft.Email(emailAddress, emailSubject, emailBody)
        CreatorType.PHONE -> QrDraft.Phone(phone)
        CreatorType.SMS -> QrDraft.Sms(smsNumber, smsBody)
        CreatorType.LOCATION -> QrDraft.Location(latitude, longitude)
        CreatorType.EVENT ->
            QrDraft.Calendar(
                eventTitle,
                eventStart.toString(),
                eventEnd.toString(),
                eventLocation,
                eventDescription,
            )
    }

private val DISPLAY_DATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm")
private val PRESET_COLORS = listOf("#111111", "#0B57F0", "#5B4BB7", "#0F766E", "#C2410C", "#B42318")

private fun String.toComposeColor(): Color = Color(("FF" + removePrefix("#")).toLong(16))
