package com.majkeylab.qrscannercreator

import android.app.Activity
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Looper
import androidx.annotation.StringRes
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w360dp-h720dp")
class ResultUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @After
    fun finishComposeTeardown() {
        shadowOf(Looper.getMainLooper()).runUntilEmpty()
    }

    @Test
    fun startupRemovesExpiredPngsWithoutEvictingActiveSharesOrOtherFiles() {
        val directory = RuntimeEnvironment.getApplication().cacheDir.resolve("shared").apply { mkdirs() }
        val keep = List(8) { directory.resolve("qr-code-$it.png").apply { writeText("active") } }
        val expired = listOf("qr-code.png", "qr-code-100.png").map(directory::resolve)
        val other = listOf("qr-codebook.png", "image.png", "qr-code-100.txt").map(directory::resolve)
        for (file in expired + other) {
            file.writeText("old")
            assertTrue(file.setLastModified(System.currentTimeMillis() - 25L * 60 * 60 * 1_000))
        }
        Robolectric.buildActivity(MainActivity::class.java).setup().use {
            compose.waitUntil {
                shadowOf(Looper.getMainLooper()).idle()
                expired.none { it.exists() }
            }
            keep.forEach { assertEquals("active", it.readText()) }
            other.forEach { assertEquals("old", it.readText()) }
        }
    }

    @Test
    fun websiteShowsActualHostAndCanBePresentedWithoutOpeningOrSharing() {
        launchWithResult("https://example.org@example.com/menu").use { controller ->
            val activity = controller.get()
            compose.onNodeWithText("example.com").assertIsDisplayed()
            node(R.string.open_link).assertIsDisplayed()
            showQr()
            node(R.string.back_to_result).performScrollTo().performClick()
            assertNull(shadowOf(activity).nextStartedActivity)
            node(R.string.clear_result).performScrollTo().performClick()
            compose.onNodeWithText("example.com").assertDoesNotExist()
            node(R.string.scan_button).assertIsDisplayed()
        }
    }

    @Test
    fun mixedCaseLinkRoutesToTheDisplayedHostAndPreservesThePath() {
        launchWithResult("HTTPS://login.example.org@Example.com/Menu?q=A%2Fb#Top").use { controller ->
            compose.onNodeWithText("Example.com").assertIsDisplayed()
            node(R.string.open_link).performScrollTo().performClick()
            val intent = checkNotNull(shadowOf(controller.get()).nextStartedActivity)
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals("https://login.example.org@Example.com/Menu?q=A%2Fb#Top", intent.dataString)
            assertEquals("Example.com", intent.data?.host)
        }
    }

    @Test
    fun smsOpensOnlyTheRecipientWithTheExactDisplayedMessage() {
        val message = "  Hi, 5:30; C:\\new + %20  "
        launchWithResult("SMSTO:+123:$message").use { controller ->
            compose.onNodeWithText("+123\n$message").assertIsDisplayed()
            node(R.string.write_sms).performScrollTo().performClick()
            val intent = checkNotNull(shadowOf(controller.get()).nextStartedActivity)
            assertEquals(Intent.ACTION_SENDTO, intent.action)
            assertEquals("smsto", intent.data?.scheme)
            assertEquals("+123", intent.data?.schemeSpecificPart)
            assertEquals(message, intent.getStringExtra("sms_body"))
        }
    }

    @Test
    fun longScannedTextKeepsItsWhitespaceWhenCopiedAndShownAsQr() {
        val raw = " \n" + "Long scanned text. ".repeat(80) + "\t "
        launchWithResult(raw).use { controller ->
            val activity = controller.get()
            compose.onNodeWithText(raw).assertIsDisplayed()
            node(R.string.copy).performScrollTo().performClick()
            val clipboard = activity.getSystemService(ClipboardManager::class.java)
            assertEquals(raw, clipboard.primaryClip!!.getItemAt(0).text.toString())

            showQr()
            compose.onNode(hasText(raw) and hasAnyAncestor(isDialog())).assertIsDisplayed()
            node(R.string.share_qr_code).performScrollTo().performClick()
            compose.waitUntil(timeoutMillis = 10_000) {
                shadowOf(Looper.getMainLooper()).idle()
                isEnabled().matches(node(R.string.share_qr_code).fetchSemanticsNode())
            }
            val png = checkNotNull(activity.cacheDir.resolve("shared").listFiles()).single()
            val image = checkNotNull(BitmapFactory.decodeFile(png.path))
            val pixels = IntArray(image.width * image.height)
            image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
            assertEquals(raw, decodeQrPixels(image.width, image.height, pixels))
        }
    }

    @Test
    fun clearedResultCanBeRestoredUntilUndoExpires() {
        launchWithResult("WIFI:T:WPA;S:Lab;P:synthetic123;;").use { controller ->
            node(R.string.clear_result).performScrollTo().performClick()
            compose.onNodeWithText("Lab").assertDoesNotExist()
            controller.recreate()
            node(R.string.undo).performClick()
            compose.onNodeWithText("Lab").assertIsDisplayed()

            val activity = controller.get()
            compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
            node(R.string.undo).assertIsDisplayed()
            compose.mainClock.advanceTimeBy(15_000)
            node(R.string.undo).assertDoesNotExist()
            node(R.string.scan_button).assertIsDisplayed()
            assertNull(ViewModelProvider(activity)[ScanSession::class.java].cleared)
        }
    }

    @Test
    fun wifiCopiesOnlyTheRequestedFieldAndConfirmsSharingCredentials() {
        val raw = "WIFI:T:WPA;S:Lab;P:synthetic123;H:true;;"
        launchWithResult(raw).use { controller ->
            controller.recreate()
            val activity = controller.get()
            val clipboard = activity.getSystemService(ClipboardManager::class.java)
            compose.onNodeWithText("Lab").assertIsDisplayed()
            compose.onNodeWithText("synthetic123", substring = true).assertDoesNotExist()
            node(R.string.copy_network).performScrollTo().performClick()
            assertEquals("Lab", clipboard.primaryClip!!.getItemAt(0).text.toString())
            node(R.string.copy_password).performScrollTo().performClick()
            assertEquals("synthetic123", clipboard.primaryClip!!.getItemAt(0).text.toString())
            assertTrue(clipboard.primaryClip!!.description.extras!!.getBoolean("android.content.extra.IS_SENSITIVE"))

            showQr()
            val notice = activity.getString(R.string.wifi_code_notice)
            compose.onNode(hasText(notice) and hasAnyAncestor(isDialog())).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("synthetic123", substring = true).assertDoesNotExist()
            node(R.string.back_to_result).performScrollTo().performClick()
            node(R.string.share_qr_content).performScrollTo().performClick()
            node(R.string.share_wifi_warning).assertIsDisplayed()
            node(android.R.string.cancel).performClick()
            assertNull(shadowOf(activity).nextStartedActivity)
            node(R.string.share_qr_content).performScrollTo().performClick()
            node(R.string.share).performClick()
            val chooser = checkNotNull(shadowOf(activity).nextStartedActivity)
            assertEquals(Intent.ACTION_CHOOSER, chooser.action)
            @Suppress("DEPRECATION")
            val send = checkNotNull(chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
            assertEquals(raw, send.getStringExtra(Intent.EXTRA_TEXT))
        }
    }

    private fun node(@StringRes id: Int) = compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(id))

    private fun showQr() {
        node(R.string.show_qr).performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 10_000) {
            shadowOf(Looper.getMainLooper()).idle()
            val share = RuntimeEnvironment.getApplication().getString(R.string.share_qr_code)
            compose.onAllNodes(hasText(share)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun launchWithResult(content: String) =
        Robolectric.buildActivity(MainActivity::class.java).setup().apply {
            val activity = get()
            node(R.string.scan_button).performScrollTo().performClick()
            val request = checkNotNull(shadowOf(activity).nextStartedActivityForResult)
            assertEquals(ScannerActivity::class.java.name, request.intent.component?.className)
            // Some Robolectric versions also record a result launch in the regular activity queue.
            shadowOf(activity).nextStartedActivity?.let { assertEquals(request.intent.component, it.component) }
            val data = Intent().putExtra(ScannerActivity.EXTRA_RESULT, content)
            assertTrue(activity.activityResultRegistry.dispatchResult(request.requestCode, Activity.RESULT_OK, data))
        }
}
