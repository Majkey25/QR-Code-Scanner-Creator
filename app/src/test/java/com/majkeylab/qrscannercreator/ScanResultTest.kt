package com.majkeylab.qrscannercreator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanResultTest {
    @Test
    fun webUrlAcceptsOnlyHttpAndHttps() {
        assertEquals("https://example.com/path", safeWebUrl("https://example.com/path"))
        assertEquals("http://example.com", safeWebUrl("http://example.com"))
        assertNull(safeWebUrl("javascript:alert(1)"))
        assertNull(safeWebUrl("file:///data/user/0/private"))
        assertNull(safeWebUrl("not a url"))
    }

    @Test
    fun surroundingWhitespaceIsIgnoredForRecognitionButKeptInTheRawValue() {
        val contents = mapOf(
            "https://example.com/menu" to ScanAction.OPEN_WEB,
            "WIFI:T:WPA;S:Lab;P:synthetic1;;" to ScanAction.CONNECT_WIFI,
            "BEGIN:VCARD\nFN:Jane\nEND:VCARD" to ScanAction.ADD_CONTACT,
            "tel:123" to ScanAction.DIAL,
            "MATMSG:TO:jane@example.com;;" to ScanAction.EMAIL,
            "mailto:jane@example.com" to ScanAction.EMAIL,
            "SMSTO:123:Hi" to ScanAction.SMS,
            "sms:123" to ScanAction.SMS,
            "geo:50,14" to ScanAction.MAPS,
            "BEGIN:VCALENDAR\nDTSTART:20260824T150000\nDTEND:20260824T153000\nEND:VCALENDAR" to ScanAction.ADD_EVENT,
            "Meet at 5" to ScanAction.COPY,
        )
        for ((content, action) in contents) {
            val raw = " \n$content\t "
            val result = parseScanResult(raw)
            assertEquals(action, result.action)
            assertEquals(raw, result.raw)
        }
        assertEquals("https://example.com/menu", (parseScanResult(" https://example.com/menu\n") as ScanResult.Web).url)
    }

    @Test
    fun webHostExcludesUserInfoAndPort() {
        val url = "https://" + "accounts.example.org.".repeat(20) + ":443@example.com:8443/menu"
        assertEquals("example.com", (parseScanResult(url) as ScanResult.Web).host)
    }

    @Test
    fun webSchemesAreCaseInsensitiveButPathsQueriesAndFragmentsKeepTheirCase() {
        val suffix = "://accounts.example.org@Example.com:8443/Menu/%2F?A=B+C#Top"
        for (scheme in listOf("HTTPS", "HtTp")) {
            val raw = "  $scheme$suffix\n"
            val expected = scheme.lowercase() + suffix
            assertEquals(expected, QrDraft.Website(raw).payload().getOrThrow())
            val web = parseScanResult(raw) as ScanResult.Web
            assertEquals(raw, web.raw)
            assertEquals(expected, web.url)
            assertEquals("Example.com", web.host)
        }
        val bare = "example.com:8443/Jump?next=HTTPS://Other.example/Case"
        assertEquals("https://$bare", QrDraft.Website(bare).payload().getOrThrow())
        assertEquals(ScanResult.Text(bare), parseScanResult(bare))
    }

    @Test
    fun onlyUnambiguousWebsiteDestinationsCanBeOpened() {
        for (value in listOf(
            "https:/example.org", "HTTPS://example.org:65536", "https://example.org:",
            "https://example.org\\@example.com", "https://example.org@bad@example.com",
            "https://example%2Eorg", "HTTPS://běžím.cz", "https://127.000.0.1",
            "https://2130706433", "https://0x7f000001", "https://https://example.org",
        )) {
            assertEquals(value, ScanResult.Text(value), parseScanResult(value))
            val error = QrDraft.Website(value).payload().exceptionOrNull() as QrInputError
            assertEquals(value, R.string.invalid_website, error.messageId)
        }
        for (value in listOf("name@example.org", "mailto:person@example.org", "tel:123", "ftp://example.com", "HTTPS:example.com")) {
            assertTrue(value, QrDraft.Website(value).payload().isFailure)
        }
        for (host in listOf("xn--bcher-kva.example", "127.0.0.1", "[::1]")) {
            val url = "https://$host/Menu"
            assertEquals(url, QrDraft.Website(url).payload().getOrThrow())
            assertEquals(host, (parseScanResult(url) as ScanResult.Web).host)
        }
    }

    @Test
    fun smsUriQueryAndLiteralBodyUseDifferentEscapingRules() {
        val query = "sms:%2B123?body=%20Hi%2C%205%3A30%20+%20%2520"
        assertEquals(ScanResult.Sms("+123", " Hi, 5:30 + %20", query), parseScanResult(query))
        val literal = "  smsto:+123:  Hi, 5:30?body=%20\\n  "
        assertEquals(ScanResult.Sms("+123", "  Hi, 5:30?body=%20\\n  ", literal), parseScanResult(literal))
        for (value in listOf("SMSTO::Hi", "sms:123?body=%ZZ", "SMSTO:123?body=other:Hi")) {
            assertEquals(ScanResult.Text(value), parseScanResult(value))
        }
    }

    @Test
    fun resultTypesExposeOneSafePrimaryAction() {
        assertEquals(ScanAction.OPEN_WEB, ScanResult.Web("https://example.com").action)
        assertEquals(ScanAction.CONNECT_WIFI, ScanResult.Wifi("Guest", "", WifiEncryption.OPEN).action)
        assertEquals(ScanAction.COPY, ScanResult.Text("hello").action)
    }

    @Test
    fun rawParserUnderstandsWifiAndEscapes() {
        val result = parseScanResult("WIFI:T:WPA;S:Cafe\\;5G;P:password123;H:false;;")

        assertEquals(
            ScanResult.Wifi(
                ssid = "Cafe;5G",
                password = "password123",
                encryption = WifiEncryption.WPA,
                raw = "WIFI:T:WPA;S:Cafe\\;5G;P:password123;H:false;;",
            ),
            result,
        )
    }

    @Test
    fun hiddenWifiFromCreatorStaysHiddenWhenScanned() {
        val raw = QrDraft.Wifi("Test;Lab", "synthetic1", WifiSecurity.WPA, hidden = true).payload().getOrThrow()

        assertEquals(
            ScanResult.Wifi("Test;Lab", "synthetic1", WifiEncryption.WPA, raw, hidden = true),
            parseScanResult(raw),
        )
    }

    @Test
    fun wpa3AndSaeKeepTheirSecurityModeWithoutAHiddenFlag() {
        for (type in listOf("WPA3", "SAE")) {
            val raw = "WIFI:T:$type;S:Lab;P:synthetic2;;"

            assertEquals(
                ScanResult.Wifi("Lab", "synthetic2", WifiEncryption.WPA3, raw, hidden = false),
                parseScanResult(raw),
            )
        }
    }

    @Test
    fun rawParserUnderstandsVcard() {
        val raw = "BEGIN:VCARD\nVERSION:3.0\nFN:Jane Doe\nTEL:+420123456789\nEMAIL:jane@example.com\nEND:VCARD"
        val result = parseScanResult(raw)

        assertEquals(
            ScanResult.Contact(
                name = "Jane Doe",
                phone = "+420123456789",
                email = "jane@example.com",
                organization = "",
                raw = raw,
            ),
            result,
        )
    }

    @Test
    fun rawParserKeepsUnsafeUriAsText() {
        assertEquals(ScanResult.Text("javascript:alert(1)"), parseScanResult("javascript:alert(1)"))
    }

    @Test
    fun rawParserReadsOpaqueMailtoQuery() {
        val raw = "mailto:jane@example.com?subject=Hello&body=See%20you"

        assertEquals(
            ScanResult.Email("jane@example.com", "Hello", "See you", raw),
            parseScanResult(raw),
        )
    }

    @Test
    fun mailtoPreservesPlusAndDecodesPercentEscapesOnce() {
        val raw = "mailto:jane+qr%2Btag@example.com?subject=C%2B%2B+notes&body=A%20B%252B%C4%8D"

        assertEquals(
            ScanResult.Email("jane+qr+tag@example.com", "C+++notes", "A B%2Bč", raw),
            parseScanResult(raw),
        )
    }

    @Test
    fun invalidMailtoEscapeRemainsText() {
        val raw = "mailto:jane@example.com?subject=%ZZ"

        assertEquals(ScanResult.Text(raw), parseScanResult(raw))
    }
}
