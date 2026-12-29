package com.majkeylab.qrscannercreator

import com.google.zxing.BarcodeFormat
import com.google.zxing.Result
import com.google.zxing.client.result.AddressBookParsedResult
import com.google.zxing.client.result.ResultParser
import com.google.zxing.client.result.SMSParsedResult
import com.google.zxing.client.result.TextParsedResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrPayloadTest {
    @Test
    fun textRejectsBlankContent() {
        assertTrue(QrDraft.Text("  ").payload().isFailure)
    }

    @Test
    fun textPreservesWhitespaceAndPunctuationForBothReaders() {
        val text = " \n  Hi, 5:30; C:\\new\\folder  \t"
        val payload = QrDraft.Text(text).payload().getOrThrow()
        assertEquals(text, payload)
        assertEquals(text, (parseWithZxing(payload) as TextParsedResult).text)
        assertEquals(ScanResult.Text(text), parseScanResult(payload))
    }

    @Test
    fun emailRejectsEmptyOrMalformedLabelsAndKeepsUnicodeDomains() {
        for (domain in listOf(".", ".org", "a..org", "example.", "-a.org", "a-.org", "a/b.org", "a".repeat(64))) {
            val error = QrDraft.Email("qa@$domain").payload().exceptionOrNull() as QrInputError
            assertEquals(R.string.invalid_email, error.messageId)
        }
        val payload = QrDraft.Email("qa@příklad.cz").payload().getOrThrow()
        assertEquals("qa@příklad.cz", (parseScanResult(payload) as ScanResult.Email).address)
    }

    @Test
    fun emailRejectsEmptyUnquotedPartsWithoutRewritingTheRecipient() {
        for (local in listOf(".user", "user.", "first..last", "user,name", "<user>", "user\"name")) {
            assertTrue(local, QrDraft.Email("$local@example.org").payload().isFailure)
        }
        for (local in listOf("first.last+show", "o'connor", "\"first..last\"", "příjemce")) {
            val address = "$local@example.org"
            val payload = QrDraft.Email(address).payload().getOrThrow()
            assertEquals(address, (parseScanResult(payload) as ScanResult.Email).address)
        }
    }

    @Test
    fun emailKeepsIndentationTrailingLineBreaksAndLiteralSeparators() {
        val subject = " Agenda: 12, 14; 15 "
        val body = "\n    Meet at 9:30; path C:\\new\\folder\n\n"
        val payload = QrDraft.Email(" name@example.org ", subject, body).payload().getOrThrow()
        assertEquals(ScanResult.Email("name@example.org", subject, body, payload), parseScanResult(payload))
    }

    @Test
    fun smsBodyIsLiteralForBothReaders() {
        val number = "+420123456789"
        for (body in listOf("Hi, 5:30", "  Hi, 5:30; C:\\new\\folder\nČau? + %20  ", "  ", "")) {
            val payload = QrDraft.Sms(" $number ", body).payload().getOrThrow()
            assertEquals("SMSTO:$number:$body", payload)
            val sms = parseWithZxing(payload) as SMSParsedResult
            assertEquals(number, sms.numbers.single())
            assertEquals(body, sms.body)
            assertEquals(ScanResult.Sms(number, body, payload), parseScanResult(payload))
        }
    }

    @Test
    fun smsCannotMovePartOfTheRecipientIntoTheMessage() {
        for (number in listOf(" ", "123:456", "123?body=other", "123\n456")) {
            assertTrue(QrDraft.Sms(number, "Hi").payload().isFailure)
        }
        assertEquals("SMSTO:+1 (555) 123-4567:Hi", QrDraft.Sms("+1 (555) 123-4567", "Hi").payload().getOrThrow())
    }

    @Test
    fun websiteAddsHttpsAndRejectsUnsafeSchemes() {
        assertEquals("https://example.com/path", QrDraft.Website("example.com/path").payload().getOrThrow())
        assertTrue(QrDraft.Website("javascript:alert(1)").payload().isFailure)
        val error = QrDraft.Website("not a url").payload().exceptionOrNull() as QrInputError
        assertEquals(R.string.invalid_website, error.messageId)
    }

    @Test
    fun networkNameIsPreservedExactlyAndOpenNetworksOmitPreviousPasswords() {
        val draft = QrDraft.Wifi(" Lab ", "previous", WifiSecurity.OPEN, hidden = true)
        val result = parseScanResult(draft.payload().getOrThrow()) as ScanResult.Wifi
        assertEquals(" Lab ", result.ssid)
        assertEquals("", result.password)
        assertTrue(result.hidden)
    }

    @Test
    fun wifiEscapesReservedCharacters() {
        val payload =
            QrDraft.Wifi(
                ssid = "Cafe;5G\\",
                password = "p:ass,word",
                security = WifiSecurity.WPA,
                hidden = true,
            ).payload().getOrThrow()

        assertEquals("WIFI:T:WPA;S:Cafe\\;5G\\\\;P:p\\:ass\\,word;H:true;;", payload)
    }

    @Test
    fun contactFieldsAreOptionalButShareTheStandaloneChecks() {
        assertTrue(QrDraft.Contact("Example").payload().isSuccess)
        for (invalid in listOf("broken..mail@example.com", "qa@.org", "not an address")) {
            val error = QrDraft.Contact("Example", email = invalid).payload().exceptionOrNull() as QrInputError
            assertEquals(R.string.invalid_email, error.messageId)
        }
        val payload = QrDraft.Contact("Example", email = " qa@příklad.cz ").payload().getOrThrow()
        assertEquals("qa@příklad.cz", (parseWithZxing(payload) as AddressBookParsedResult).emails.single())
    }

    @Test
    fun dialStringsKeepFormattingButRejectWordsAndMultiplePrefixes() {
        for (invalid in listOf("call me", "++44 123", "12+34", "123\n456", "123?message=hi", ",123", ";123", "+( ),123")) {
            assertTrue(QrDraft.Phone(invalid).payload().isFailure)
            assertTrue(QrDraft.Contact("Example", phone = invalid).payload().isFailure)
        }
        for (number in listOf("+420 123 456 789", "+1 (555) 123-4567", "123,45")) {
            val code = QrDraft.Phone(" $number ").payload().getOrThrow()
            assertEquals("tel:$number", code)
            assertEquals(ScanResult.Phone(number, code), parseScanResult(code))
        }
    }

    @Test
    fun importedNumbersKeepTheirDestinationAcrossBothForms() {
        for ((source, expected) in listOf(
            "777/123 456" to "777 123 456",
            "\u200e+420\u00a0123\u2011456\u200f" to "+420 123-456",
            "\u061c+49\u202f30\u20071234" to "+49 30 1234",
        )) {
            val phone = QrDraft.Phone(source).payload().getOrThrow()
            assertEquals(ScanResult.Phone(expected, phone), parseScanResult(phone))
            val card = QrDraft.Contact("Example", phone = source).payload().getOrThrow()
            assertEquals(expected, (parseWithZxing(card) as AddressBookParsedResult).phoneNumbers.single())
        }
    }

    @Test
    fun dialCodeKeepsTheHashOutOfTheUriFragment() {
        val code = QrDraft.Phone("*123#").payload().getOrThrow()
        assertEquals("tel:*123%23", code)
        assertEquals("*123#", java.net.URI(code).schemeSpecificPart)
        assertEquals(ScanResult.Phone("*123#", code), parseScanResult(code))
        assertEquals(ScanResult.Phone("*123#", "tel:*123#"), parseScanResult("tel:*123#"))
    }

    @Test
    fun contactCreatesVcardWithEscapedFields() {
        val payload =
            QrDraft.Contact(
                name = "Doe; Jane",
                phone = "+420123456789",
                email = "jane@example.com",
                organization = "ACME, s.r.o.",
            ).payload().getOrThrow()

        assertEquals(
            "BEGIN:VCARD\r\nVERSION:3.0\r\nN:Doe\\; Jane;;;;\r\nFN:Doe\\; Jane\r\n" +
                "ORG:ACME\\, s.r.o.\r\nTEL:+420123456789\r\nEMAIL:jane@example.com\r\nEND:VCARD\r\n",
            payload,
        )
        val contact = parseWithZxing(payload) as AddressBookParsedResult
        assertEquals("Doe; Jane", contact.names.single())
        assertEquals("+420123456789", contact.phoneNumbers.single())
        assertEquals("jane@example.com", contact.emails.single())
        assertEquals(
            ScanResult.Contact("Doe; Jane", "+420123456789", "jane@example.com", "ACME, s.r.o.", payload),
            parseScanResult(payload),
        )
    }

    private fun parseWithZxing(payload: String) =
        ResultParser.parseResult(Result(payload, null, null, BarcodeFormat.QR_CODE))

    @Test
    fun locationValidatesCoordinateRange() {
        assertEquals("geo:50.087,14.421", QrDraft.Location("50.087", "14.421").payload().getOrThrow())
        assertEquals("geo:50.087,-14.421", QrDraft.Location("50,087", "-14,421").payload().getOrThrow())
        assertTrue(QrDraft.Location("91", "14.421").payload().isFailure)
        assertTrue(QrDraft.Location("north", "east").payload().isFailure)
    }

    @Test
    fun calendarRequiresEndAfterStart() {
        val valid =
            QrDraft.Calendar(
                title = "Dentist",
                start = "2026-08-24T15:00",
                end = "2026-08-24T15:30",
                location = "Prague",
                description = "Check-up",
            ).payload().getOrThrow()

        assertTrue(valid.contains("DTSTART:20260824T150000"))
        assertTrue(
            QrDraft.Calendar(
                title = "Dentist",
                start = "2026-08-24T15:30",
                end = "2026-08-24T15:00",
            ).payload().isFailure,
        )
    }

    @Test
    fun styleRejectsInvalidColorsAndWeakContrast() {
        assertTrue(QrStyle(foreground = "blue").parse().isFailure)
        assertTrue(QrStyle(foreground = "#777777", background = "#888888").parse().isFailure)
        val inverted = QrStyle(foreground = "#FFFFFF", finder = "#FFFFFF", background = "#000000")
        val error = inverted.parse().exceptionOrNull() as QrInputError
        assertEquals(R.string.invalid_qr_contrast, error.messageId)
        assertEquals(0xFF0B57F0.toInt(), QrStyle().parse().getOrThrow().foreground)
    }
}
