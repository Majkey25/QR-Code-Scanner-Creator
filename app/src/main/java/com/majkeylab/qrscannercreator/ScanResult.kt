package com.majkeylab.qrscannercreator

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class ScanAction {
    OPEN_WEB,
    CONNECT_WIFI,
    ADD_CONTACT,
    DIAL,
    EMAIL,
    SMS,
    MAPS,
    ADD_EVENT,
    COPY,
}

enum class WifiEncryption {
    OPEN,
    WPA,
    WPA3,
    WEP,
    UNKNOWN,
}

sealed interface ScanResult {
    val raw: String
    val action: ScanAction

    data class Web(
        val url: String,
        override val raw: String = url,
    ) : ScanResult {
        override val action: ScanAction = ScanAction.OPEN_WEB

        // The site the link opens, without any user info placed before it.
        val host: String get() = URI(url).host
    }

    data class Wifi(
        val ssid: String,
        val password: String,
        val encryption: WifiEncryption,
        override val raw: String = ssid,
        val hidden: Boolean = false,
    ) : ScanResult {
        override val action: ScanAction = ScanAction.CONNECT_WIFI
    }

    data class Contact(
        val name: String,
        val phone: String,
        val email: String,
        val organization: String,
        override val raw: String,
    ) : ScanResult {
        override val action: ScanAction = ScanAction.ADD_CONTACT
    }

    data class Phone(
        val number: String,
        override val raw: String,
    ) : ScanResult {
        override val action: ScanAction = ScanAction.DIAL
    }

    data class Email(
        val address: String,
        val subject: String,
        val body: String,
        override val raw: String,
    ) : ScanResult {
        override val action: ScanAction = ScanAction.EMAIL
    }

    data class Sms(
        val number: String,
        val message: String,
        override val raw: String,
    ) : ScanResult {
        override val action: ScanAction = ScanAction.SMS
    }

    data class Geo(
        val latitude: Double,
        val longitude: Double,
        override val raw: String,
    ) : ScanResult {
        override val action: ScanAction = ScanAction.MAPS
    }

    data class Event(
        val title: String,
        val location: String,
        val description: String,
        val startMillis: Long,
        val endMillis: Long,
        override val raw: String,
    ) : ScanResult {
        override val action: ScanAction = ScanAction.ADD_EVENT
    }

    data class Text(override val raw: String) : ScanResult {
        override val action: ScanAction = ScanAction.COPY
    }
}

fun parseScanResult(raw: String): ScanResult {
    // Recognize the type without surrounding whitespace, but keep the exact scanned value.
    val content = raw.trim()
    safeWebUrl(content)?.let { return ScanResult.Web(it, raw) }
    return when {
        content.startsWith("WIFI:", ignoreCase = true) -> parseWifi(content, raw)
        content.startsWith("BEGIN:VCARD", ignoreCase = true) -> parseContact(content, raw)
        content.startsWith("MATMSG:", ignoreCase = true) -> parseMatmsg(content, raw)
        content.startsWith("mailto:", ignoreCase = true) -> parseMailto(content, raw)
        content.startsWith("tel:", ignoreCase = true) ->
            content.substringAfter(':').replace("%23", "#").takeIf(String::isNotBlank)?.let { ScanResult.Phone(it, raw) }
        content.startsWith("SMSTO:", ignoreCase = true) -> parseSms(raw, uri = false)
        content.startsWith("sms:", ignoreCase = true) -> parseSms(raw, uri = true)
        content.startsWith("geo:", ignoreCase = true) -> parseGeo(content, raw)
        content.startsWith("BEGIN:VCALENDAR", ignoreCase = true) -> parseEvent(content, raw)
        else -> null
    } ?: ScanResult.Text(raw)
}

internal fun safeWebUrl(value: String, allowBareHost: Boolean = false): String? {
    val input = value.trim()
    val url = if (input.startsWith("https://", ignoreCase = true) || input.startsWith("http://", ignoreCase = true)) {
        val scheme = input.substringBefore(':')
        scheme.lowercase() + input.substring(scheme.length)
    } else {
        if (!allowBareHost) return null
        // A bare host may have a port. Never turn a different scheme into user info or a port.
        val authority = input.substringBefore('/').substringBefore('?').substringBefore('#')
        if ('@' in authority) return null
        if (':' in authority && !authority.startsWith('[')) {
            val host = authority.substringBefore(':')
            if ('.' !in host && !host.equals("localhost", ignoreCase = true)) return null
        }
        "https://$input"
    }
    val uri = try {
        URI(url)
    } catch (_: URISyntaxException) {
        return null
    }
    val host = uri.host?.removeSuffix(".")?.takeIf(String::isNotBlank) ?: return null
    // Keep IDNs in their explicit ASCII form. Do not guess what a browser will make of an encoded host.
    val authority = uri.rawAuthority ?: return null
    if (authority.count { it == '@' } > 1 || '\\' in authority) return null
    val server = authority.substringAfterLast('@')
    if (server.any { it.code > 127 || it == '%' } || server.endsWith(':') || uri.port !in -1..65535) return null
    // Browsers can silently reinterpret an integer, octal or hex host as a different-looking IPv4 address.
    if (NUMERIC_LABEL.matches(host.substringAfterLast('.'))) {
        val parts = host.split('.')
        if (parts.size != 4 || parts.any { it.toUByteOrNull()?.toString() != it }) return null
    }
    return url
}

private fun parseWifi(content: String, raw: String): ScanResult.Wifi? {
    val fields = parseFields(content.substringAfter(':'))
    val ssid = fields["S"]?.takeIf(String::isNotBlank) ?: return null
    val encryption =
        when (fields["T"]?.uppercase()) {
            null, "", "NOPASS" -> WifiEncryption.OPEN
            "WPA", "WPA2" -> WifiEncryption.WPA
            "WPA3", "SAE" -> WifiEncryption.WPA3
            "WEP" -> WifiEncryption.WEP
            else -> WifiEncryption.UNKNOWN
        }
    return ScanResult.Wifi(ssid, fields["P"].orEmpty(), encryption, raw, hidden = fields["H"].toBoolean())
}

private fun parseContact(content: String, raw: String): ScanResult.Contact? {
    val fields = parseLines(content)
    val name = fields.firstValue("FN")
    val phone = fields.firstValue("TEL")
    val email = fields.firstValue("EMAIL")
    val organization = fields.firstValue("ORG")
    if (listOf(name, phone, email, organization).all(String::isBlank)) return null
    return ScanResult.Contact(name, phone, email, organization, raw)
}

private fun parseMatmsg(content: String, raw: String): ScanResult.Email? {
    val fields = parseFields(content.substringAfter(':'))
    val address = fields["TO"]?.takeIf(String::isNotBlank) ?: return null
    return ScanResult.Email(address, fields["SUB"].orEmpty(), fields["BODY"].orEmpty(), raw)
}

private fun parseMailto(content: String, raw: String): ScanResult.Email? =
    runCatching {
        val message = URI(content).rawSchemeSpecificPart
        val address = decode(message.substringBefore('?')).takeIf(String::isNotBlank) ?: return null
        val query = parseQuery(message.substringAfter('?', ""))
        ScanResult.Email(address, query["subject"].orEmpty(), query["body"].orEmpty(), raw)
    }.getOrNull()

internal fun String.smsRecipient(): String? = trim().takeIf { number ->
    number.any { it in '0'..'9' } && number.removePrefix("+").all { it in '0'..'9' || it in " .-()" }
}

private fun parseSms(raw: String, uri: Boolean): ScanResult.Sms? {
    val fields = raw.substringAfter(':')
    if (!uri || ':' in fields.substringBefore('?')) {
        val number = fields.substringBefore(':').smsRecipient() ?: return null
        return ScanResult.Sms(number, fields.substringAfter(':', ""), raw)
    }
    return try {
        val number = decode(fields.substringBefore('?')).smsRecipient() ?: return null
        val query = parseQuery(fields.substringAfter('?', ""))
        ScanResult.Sms(number, query["body"].orEmpty(), raw)
    } catch (_: IllegalArgumentException) {
        null
    }
}

private fun parseGeo(content: String, raw: String): ScanResult.Geo? {
    val coordinates = content.substringAfter(':').substringBefore('?').split(',', limit = 2)
    val latitude = coordinates.getOrNull(0)?.toDoubleOrNull() ?: return null
    val longitude = coordinates.getOrNull(1)?.toDoubleOrNull() ?: return null
    if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
    return ScanResult.Geo(latitude, longitude, raw)
}

private fun parseEvent(content: String, raw: String): ScanResult.Event? =
    runCatching {
        val fields = parseLines(content)
        val start = LocalDateTime.parse(fields.firstValue("DTSTART"), QR_DATE_TIME)
        val end = LocalDateTime.parse(fields.firstValue("DTEND"), QR_DATE_TIME)
        val zone = ZoneId.systemDefault()
        ScanResult.Event(
            title = fields.firstValue("SUMMARY"),
            location = fields.firstValue("LOCATION"),
            description = fields.firstValue("DESCRIPTION"),
            startMillis = start.atZone(zone).toInstant().toEpochMilli(),
            endMillis = end.atZone(zone).toInstant().toEpochMilli(),
            raw = raw,
        )
    }.getOrNull()

private fun parseFields(value: String): Map<String, String> =
    splitEscaped(value, ';').mapNotNull { field ->
        val separator = field.indexOfUnescaped(':')
        if (separator <= 0) {
            null
        } else {
            field.substring(0, separator).uppercase() to field.substring(separator + 1).unescape()
        }
    }.toMap()

private fun parseLines(value: String): List<Pair<String, String>> =
    value.lineSequence().mapNotNull { line ->
        val separator = line.indexOf(':')
        if (separator <= 0) {
            null
        } else {
            line.substring(0, separator).substringBefore(';').uppercase() to line.substring(separator + 1).unescape()
        }
    }.toList()

private fun List<Pair<String, String>>.firstValue(key: String): String =
    firstOrNull { it.first == key }?.second.orEmpty()

private fun parseQuery(value: String): Map<String, String> =
    value.split('&').mapNotNull { part ->
        val separator = part.indexOf('=')
        if (separator <= 0) null else decode(part.substring(0, separator)).lowercase() to decode(part.substring(separator + 1))
    }.toMap()

private fun splitEscaped(value: String, delimiter: Char): List<String> {
    val parts = mutableListOf<String>()
    val current = StringBuilder()
    var escaped = false
    value.forEach { character ->
        when {
            escaped -> {
                current.append('\\').append(character)
                escaped = false
            }
            character == '\\' -> escaped = true
            character == delimiter -> {
                parts += current.toString()
                current.clear()
            }
            else -> current.append(character)
        }
    }
    if (escaped) current.append('\\')
    parts += current.toString()
    return parts
}

private fun String.indexOfUnescaped(target: Char): Int {
    var escaped = false
    forEachIndexed { index, character ->
        when {
            escaped -> escaped = false
            character == '\\' -> escaped = true
            character == target -> return index
        }
    }
    return -1
}

private fun String.unescape(): String = buildString {
    var escaped = false
    this@unescape.forEach { character ->
        when {
            escaped -> {
                append(if (character == 'n') '\n' else character)
                escaped = false
            }
            character == '\\' -> escaped = true
            else -> append(character)
        }
    }
    if (escaped) append('\\')
}

private fun decode(value: String): String = URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")

private val QR_DATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
private val NUMERIC_LABEL = Regex("[0-9]+|0[xX][0-9a-fA-F]*")
