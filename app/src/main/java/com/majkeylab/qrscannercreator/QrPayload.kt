package com.majkeylab.qrscannercreator

import androidx.annotation.StringRes
import java.net.IDN
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

enum class WifiSecurity(val wireValue: String) {
    OPEN("nopass"),
    WPA("WPA"),
}

enum class ModuleShape {
    SQUARE,
    ROUNDED,
    DOTS,
}

sealed interface QrDraft {
    fun payload(): Result<String>

    data class Text(val value: String) : QrDraft {
        override fun payload(): Result<String> = buildPayload {
            value.takeIf(String::isNotBlank) ?: throw QrInputError(R.string.enter_text)
        }
    }

    // A scanned value is encoded exactly, including surrounding whitespace.
    data class Scanned(val raw: String) : QrDraft {
        override fun payload(): Result<String> = Result.success(raw)
    }

    data class Website(val value: String) : QrDraft {
        override fun payload(): Result<String> =
            buildPayload {
                val input = value.required(R.string.invalid_website)
                safeWebUrl(input, allowBareHost = true) ?: throw QrInputError(R.string.invalid_website)
            }
    }

    data class Wifi(
        val ssid: String,
        val password: String,
        val security: WifiSecurity,
        val hidden: Boolean,
    ) : QrDraft {
        override fun payload(): Result<String> =
            buildPayload {
                // Spaces at either end can be part of a network name.
                if (ssid.isBlank()) throw QrInputError(R.string.enter_network)
                if (security == WifiSecurity.WPA) {
                    if (password.length !in 8..63) throw QrInputError(R.string.invalid_wifi_password)
                }
                val secret = if (security == WifiSecurity.OPEN) "" else password
                "WIFI:T:${security.wireValue};S:${ssid.escapeWifi()};P:${secret.escapeWifi()};H:$hidden;;"
            }
    }

    data class Contact(
        val name: String,
        val phone: String = "",
        val email: String = "",
        val organization: String = "",
    ) : QrDraft {
        override fun payload(): Result<String> =
            buildPayload {
                // Keep a single display name intact instead of guessing the order of its parts.
                val displayName = name.required(R.string.enter_name).escapeVcard()
                val lines = mutableListOf("BEGIN:VCARD", "VERSION:3.0", "N:$displayName;;;;", "FN:$displayName")
                if (organization.isNotBlank()) lines += "ORG:${organization.trim().escapeVcard()}"
                if (phone.isNotBlank()) lines += "TEL:${phone.dialString().escapeVcard()}"
                if (email.isNotBlank()) lines += "EMAIL:${email.validatedAddress().escapeVcard()}"
                lines += "END:VCARD"
                lines.joinToString("\r\n", postfix = "\r\n")
            }
    }

    data class Email(
        val address: String,
        val subject: String = "",
        val body: String = "",
    ) : QrDraft {
        override fun payload(): Result<String> =
            buildPayload {
                val recipient = address.validatedAddress()
                "MATMSG:TO:${recipient.escapeField()};SUB:${subject.escapeField()};BODY:${body.escapeField()};;"
            }
    }

    data class Phone(val number: String) : QrDraft {
        override fun payload(): Result<String> = buildPayload { "tel:${number.dialString().replace("#", "%23")}" }
    }

    data class Sms(
        val number: String,
        val message: String = "",
    ) : QrDraft {
        override fun payload(): Result<String> =
            buildPayload {
                val recipient = number.smsRecipient() ?: throw QrInputError(R.string.enter_phone)
                // ZXing treats everything after the recipient separator as literal text.
                "SMSTO:$recipient:$message"
            }
    }

    data class Location(
        val latitude: String,
        val longitude: String,
    ) : QrDraft {
        override fun payload(): Result<String> =
            buildPayload {
                val lat = latitude.trim().replace(',', '.')
                val lon = longitude.trim().replace(',', '.')
                if ((lat.toDoubleOrNull() ?: Double.NaN) !in -90.0..90.0) throw QrInputError(R.string.invalid_latitude)
                if ((lon.toDoubleOrNull() ?: Double.NaN) !in -180.0..180.0) throw QrInputError(R.string.invalid_longitude)
                "geo:$lat,$lon"
            }
    }

    data class Calendar(
        val title: String,
        val start: String,
        val end: String,
        val location: String = "",
        val description: String = "",
    ) : QrDraft {
        override fun payload(): Result<String> =
            buildPayload {
                val startTime = LocalDateTime.parse(start.trim())
                val endTime = LocalDateTime.parse(end.trim())
                if (!endTime.isAfter(startTime)) throw QrInputError(R.string.invalid_event_end)
                buildList {
                    add("BEGIN:VCALENDAR")
                    add("VERSION:2.0")
                    add("BEGIN:VEVENT")
                    add("SUMMARY:${title.required(R.string.enter_event_title).escapeVcard()}")
                    add("DTSTART:${startTime.format(QR_DATE_TIME)}")
                    add("DTEND:${endTime.format(QR_DATE_TIME)}")
                    if (location.isNotBlank()) add("LOCATION:${location.trim().escapeVcard()}")
                    if (description.isNotBlank()) add("DESCRIPTION:${description.trim().escapeVcard()}")
                    add("END:VEVENT")
                    add("END:VCALENDAR")
                }.joinToString("\n")
            }
    }
}

data class QrStyle(
    val foreground: String = "#0B57F0",
    val finder: String = "#111111",
    val background: String = "#FFFFFF",
    val moduleShape: ModuleShape = ModuleShape.ROUNDED,
    val finderShape: ModuleShape = ModuleShape.SQUARE,
) {
    companion object {
        val Plain = QrStyle(foreground = "#000000", finder = "#000000", moduleShape = ModuleShape.SQUARE)
    }

    fun parse(): Result<ParsedQrStyle> =
        buildPayload {
            val parsed =
                ParsedQrStyle(
                    foreground = foreground.parseColor(),
                    finder = finder.parseColor(),
                    background = background.parseColor(),
                    moduleShape = moduleShape,
                    finderShape = finderShape,
                )
            if (contrast(parsed.foreground, parsed.background) < MIN_QR_CONTRAST ||
                contrast(parsed.finder, parsed.background) < MIN_QR_CONTRAST
            ) throw QrInputError(R.string.invalid_qr_contrast)
            parsed
        }
}

data class ParsedQrStyle(
    val foreground: Int,
    val finder: Int,
    val background: Int,
    val moduleShape: ModuleShape,
    val finderShape: ModuleShape,
)

private val QR_DATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
private const val MIN_QR_CONTRAST = 3.0

private inline fun <T> buildPayload(block: () -> T): Result<T> = runCatching(block)

internal class QrInputError(@StringRes val messageId: Int) : IllegalArgumentException()

private fun String.validatedAddress(): String {
    val recipient = required(R.string.invalid_email)
    val at = recipient.lastIndexOf('@')
    if (at !in 1..<recipient.lastIndex || at != recipient.indexOf('@') ||
        recipient.any { it.isWhitespace() || it.isISOControl() } ||
        !validEmailName(recipient.substring(0, at)) ||
        !validEmailDomain(recipient.substring(at + 1))
    ) {
        throw QrInputError(R.string.invalid_email)
    }
    return recipient
}

private fun String.dialString(): String {
    // Address books can insert grouping separators and direction marks in copied numbers.
    val number = buildString {
        for (c in this@dialString) {
            when (c) {
                '\u200e', '\u200f', '\u061c' -> continue
                '\u00a0', '\u202f', '\u2007', '/' -> append(' ')
                '\u2010', '\u2011' -> append('-')
                else -> append(c)
            }
        }
    }.trim()
    val destination = number.substringBefore(',').substringBefore(';')
    if (destination.none { it in '0'..'9' } ||
        number.removePrefix("+").any { it !in '0'..'9' && it !in " .-()*#,;" }
    ) {
        throw QrInputError(R.string.enter_phone)
    }
    return number
}

// Check label syntax without changing the address encoded in the QR code.
private fun validEmailName(name: String): Boolean {
    if (name.length >= 2 && name.first() == '"' && name.last() == '"') {
        return name.length > 2 && '"' !in name.substring(1, name.lastIndex)
    }
    return !name.startsWith('.') && !name.endsWith('.') && ".." !in name &&
        name.none { it in "(),:;<>[\\]\"" }
}

private fun validEmailDomain(domain: String): Boolean {
    val ascii = try {
        IDN.toASCII(domain, IDN.USE_STD3_ASCII_RULES)
    } catch (_: IllegalArgumentException) {
        return false
    }
    return ascii.length in 1..253 && ascii.split('.').all { it.length in 1..63 }
}

private fun String.required(@StringRes error: Int): String =
    trim().takeIf(String::isNotEmpty) ?: throw QrInputError(error)

private fun String.escapeWifi(): String = buildString {
    this@escapeWifi.forEach { character ->
        if (character in "\\;,:\"") append('\\')
        append(character)
    }
}

private fun String.escapeField(): String =
    replace("\\", "\\\\").replace(";", "\\;").replace(":", "\\:").replace(",", "\\,")

private fun String.escapeVcard(): String =
    replace("\\", "\\\\").replace("\r\n", "\n").replace("\r", "\n")
        .replace("\n", "\\n").replace(";", "\\;").replace(",", "\\,")

private fun String.parseColor(): Int {
    if (length != 7 || first() != '#' || drop(1).any { it !in '0'..'9' && it.lowercaseChar() !in 'a'..'f' }) {
        throw QrInputError(R.string.invalid_qr_color)
    }
    return (0xFF000000 or drop(1).toLong(16)).toInt()
}

private fun contrast(ink: Int, background: Int): Double =
    (background.luminance() + 0.05) / (ink.luminance() + 0.05)

private fun Int.luminance(): Double {
    fun channel(shift: Int): Double {
        val value = ((this ushr shift) and 0xFF) / 255.0
        return if (value <= 0.04045) value / 12.92 else Math.pow((value + 0.055) / 1.055, 2.4)
    }
    return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
}
