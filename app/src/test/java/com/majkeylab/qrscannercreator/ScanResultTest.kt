package com.majkeylab.qrscannercreator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
