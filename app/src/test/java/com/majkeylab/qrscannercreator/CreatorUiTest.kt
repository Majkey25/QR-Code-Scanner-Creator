package com.majkeylab.qrscannercreator

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.Parcel
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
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
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w400dp-h900dp")
class CreatorUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @After
    fun finishComposeTeardown() {
        shadowOf(Looper.getMainLooper()).runUntilEmpty()
    }

    @Test
    fun pausingDuringGenerationDiscardsThePreviewAndAllowsRetry() {
        launchCreator().use { controller ->
            compose.onNode(hasSetTextAction()).performTextInput("Meet at 5")
            node(R.string.generate_qr).performScrollTo().performSemanticsAction(SemanticsActions.OnClick) { click ->
                click()
                controller.pause()
            }
            controller.resume().visible()
            waitForGeneration()
            node(R.string.preview).assertDoesNotExist()
            node(R.string.generate_qr).performClick()
            waitForGeneration()
            node(R.string.share_qr_code).assertIsEnabled()
        }
    }

    @Test
    fun websiteOpensACheckedPreviewAndReturnsToTheSameDraft() {
        launchCreator().use { controller ->
            node(R.string.type_website).performClick()
            node(R.string.website).performTextInput("example.com/menu")
            node(R.string.generate_qr).performScrollTo().performClick()
            waitForGeneration()
            val activity = controller.get()
            compose.onNodeWithText("https://example.com/menu").assertIsDisplayed()
            compose.onNodeWithText(activity.getString(R.string.checked_qr, 2048, 2048)).assertIsDisplayed()
            node(R.string.share_qr_code).assertIsDisplayed()
            assertNull(shadowOf(activity).nextStartedActivity)

            val qr = compose.onNodeWithContentDescription(activity.getString(R.string.qr_preview))
            qr.performClick()
            node(R.string.share_qr_code).assertDoesNotExist()
            val close = compose.onNodeWithContentDescription(activity.getString(R.string.exit_full_screen))
            close.assertIsDisplayed().performClick()
            node(R.string.full_screen).performScrollTo().performClick()
            close.assertIsDisplayed()
            qr.performClick()
            controller.recreate()
            node(R.string.share_qr_code).assertIsDisplayed()
            node(R.string.edit_qr).performClick()
            node(R.string.website).assertTextContains("example.com/menu")
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // Truncation depends on real text wrapping.
    fun longUserInfoCannotHideTheHostAndTheFullAddressCanBeRead() {
        launchCreator().use { controller ->
            val address = "accounts.example.org.".repeat(25) + "@example.com/menu?id=42"
            node(R.string.type_website).performClick()
            node(R.string.website).performTextInput("https://$address")
            node(R.string.generate_qr).performScrollTo().performClick()
            waitForGeneration()
            assertFalse(compose.onNodeWithText("example.com").assertIsDisplayed().isTruncated())
            val url = compose.onNode(hasText("https://$address") and hasAnyAncestor(isDialog()))
            assertTrue(url.isTruncated())
            node(R.string.show_more).performScrollTo().performClick()
            assertFalse(url.isTruncated())
            node(R.string.show_less).assertExists()
            assertNull(shadowOf(controller.get()).nextStartedActivity)
        }
    }

    @Test
    fun onlyPlainCodesWithoutALogoGoBeyondTheHighCorrectionLimit() = runBlocking<Unit> {
        val text = "x".repeat(1_201)
        val logo = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        for ((style, image) in listOf(QrStyle.Plain to logo, QrStyle() to null)) {
            val failure = runCatching { QrRenderer.verifiedBitmap(text, style, image) }.exceptionOrNull()
            assertEquals(R.string.qr_too_long, (failure as QrInputError).messageId)
        }
        assertEquals(2048, QrRenderer.verifiedBitmap(text, QrStyle.Plain, null).width)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun smsPreviewExpandsTheExactMessageBeforeSharing() {
        launchCreator().use { controller ->
            val body = "  Hi, 5:30; C:\\new + %20\nLine 2\nLine 3\nLine 4  "
            node(R.string.type_sms).performClick()
            node(R.string.phone_number).performTextInput("+123")
            node(R.string.message).performTextReplacement(body)
            node(R.string.generate_qr).performScrollTo().performClick()
            waitForGeneration()
            compose.onNode(hasText("+123") and hasAnyAncestor(isDialog())).assertIsDisplayed()
            val message = compose.onNode(hasText(body) and hasAnyAncestor(isDialog()))
            assertTrue(message.isTruncated())
            node(R.string.show_more).performScrollTo().performClick()
            assertFalse(message.isTruncated())
            node(R.string.show_less).performScrollTo().performClick()
            assertTrue(message.isTruncated())
            node(R.string.share_qr_code).performScrollTo().assertIsEnabled()
            assertNull(shadowOf(controller.get()).nextStartedActivity)
        }
    }

    @Test
    fun defaultDesignOffersAPlainCodeAt1201BytesAndPreservesTheText() {
        launchCreator().use {
            val text = " " + "x".repeat(1_199) + " "
            compose.onNode(hasSetTextAction()).performTextReplacement(text)
            node(R.string.generate_qr).performScrollTo().performClick()
            waitForGeneration()
            node(R.string.qr_style_too_long).assertIsDisplayed()
            node(R.string.use_plain_qr).performScrollTo().performClick()
            waitForGeneration()
            compose.onNode(hasText(text) and hasAnyAncestor(isDialog())).assertIsDisplayed()
            node(R.string.share_qr_code).performScrollTo().assertIsEnabled()
            node(R.string.edit_qr).performScrollTo().performClick()
            compose.onNode(hasSetTextAction()).assertTextContains(text)
        }
    }

    @Test
    fun oversizedPlainCodeAsksForLessTextWithoutOfferingTheSameRetry() {
        launchCreator().use {
            compose.onNode(hasSetTextAction()).performTextReplacement("x".repeat(2_953))
            node(R.string.generate_qr).performScrollTo().performClick()
            waitForGeneration()
            node(R.string.use_plain_qr).performScrollTo().performClick()
            waitForGeneration()
            node(R.string.qr_too_long).assertIsDisplayed()
            node(R.string.use_plain_qr).assertDoesNotExist()
            node(R.string.share_qr_code).assertDoesNotExist()
        }
    }

    @Test
    fun unreadableStyleOffersAPrintableCopyWithoutOverwritingTheDesign() {
        launchCreator().use {
            compose.onNode(hasSetTextAction()).performTextInput("Paper menu")
            node(R.string.show_appearance).performScrollTo().performClick()
            scrollTo(R.string.foreground_color).performTextReplacement("#FFFFFF")
            scrollTo(R.string.generate_qr).performClick()
            waitForGeneration()
            node(R.string.invalid_qr_contrast).assertIsDisplayed()
            node(R.string.share_qr_code).assertDoesNotExist()
            node(R.string.use_plain_qr).performScrollTo().performClick()
            waitForGeneration()
            node(R.string.share_qr_code).assertIsEnabled()
            node(R.string.edit_qr).performClick()
            scrollTo(R.string.foreground_color).assertTextContains("#FFFFFF")
            scrollTo(R.string.content_type)
            compose.onNode(hasSetTextAction() and hasText("Paper menu")).assertExists()
        }
    }

    @Test
    fun messageDraftsDoNotCrossBetweenSmsAndEmail() {
        launchCreator().use {
            node(R.string.type_phone).performClick()
            node(R.string.phone_number).performTextInput("123456")
            node(R.string.type_email).performClick()
            node(R.string.message).performTextInput("Email draft")
            node(R.string.type_sms).performClick()
            node(R.string.phone_number).assertTextContains("")
            node(R.string.message).assertTextContains("")
            node(R.string.message).performTextInput("SMS draft")
            node(R.string.type_email).performClick()
            node(R.string.message).assertTextContains("Email draft")
        }
    }

    @Test
    fun doubleTapWritesOneFullSizePngAndReportsProviderFailure() {
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val lookup = AtomicReference<Thread>()
            val missingProvider = object : ContextWrapper(activity) {
                override fun getPackageName() = "test.missing"

                override fun getPackageManager(): PackageManager {
                    lookup.set(Thread.currentThread())
                    return super.getPackageManager()
                }
            }
            activity.showCreator { QrRenderer.share(missingProvider, it) }
            val content = "Příliš žluťoučký kůň + 42"
            compose.onNode(hasSetTextAction()).performTextInput(content)
            node(R.string.generate_qr).performScrollTo().performClick()
            waitForGeneration()
            node(R.string.share_qr_code).performScrollTo().performSemanticsAction(SemanticsActions.OnClick) { click ->
                click()
                click()
            }
            // Wait for the full 2048px PNG encode and the provider result.
            compose.waitUntil(timeoutMillis = 10_000) {
                shadowOf(Looper.getMainLooper()).idle()
                isEnabled().matches(node(R.string.share_qr_code).fetchSemanticsNode())
            }
            node(R.string.share_image_failed).assertExists()
            assertNotSame(Looper.getMainLooper().thread, checkNotNull(lookup.get()))
            assertNull(shadowOf(activity).nextStartedActivity)
            val png = checkNotNull(activity.cacheDir.resolve("shared").listFiles()).single()
            val bitmap = checkNotNull(BitmapFactory.decodeFile(png.path))
            assertEquals(2048, bitmap.width)
            assertEquals(2048, bitmap.height)
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            assertEquals(content, decodeQrPixels(bitmap.width, bitmap.height, pixels))
        }
    }

    @Test
    fun lateShareTapCannotShareAReplacementPreview() = runBlocking<Unit> {
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            val image = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            val first = QrPreview(image, parseScanResult("first"))
            val second = QrPreview(image, parseScanResult("second"))
            val preview = mutableStateOf<QrPreview?>(first)
            val presentation = QrPresentation(controller.get().lifecycle, this, preview)
            var attempts = 0

            // A detached Compose button can no longer invoke its semantics action.
            val lateTap = { presentation.share(first) { attempts++ } }
            preview.value = second
            lateTap()
            assertEquals(0, attempts)
            presentation.share(second) { attempts++ }
            assertEquals(1, attempts)
        }
    }

    @Test
    fun editingAndRecreationCancelPendingShares() {
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            var attempts = 0
            var cancelled = 0
            controller.get().showCreator {
                attempts++
                try {
                    awaitCancellation()
                } finally {
                    cancelled++
                }
            }
            val input = compose.onNode(hasSetTextAction())
            input.performTextInput("first")
            node(R.string.generate_qr).performScrollTo().performClick()
            waitForGeneration()
            node(R.string.share_qr_code).performScrollTo().performClick()
            node(R.string.share_qr_code).assertIsNotEnabled()
            node(R.string.edit_qr).performClick()
            input.performScrollTo().performTextReplacement("second")
            waitForGeneration()
            assertEquals(1, cancelled)
            node(R.string.share_qr_code).assertDoesNotExist()

            node(R.string.generate_qr).performScrollTo().performClick()
            waitForGeneration()
            assertEquals(1, attempts)
            node(R.string.share_qr_code).performScrollTo().performClick()
            assertEquals(2, attempts)
            controller.recreate()
            compose.waitForIdle()
            assertEquals(2, cancelled)
        }
    }

    @Test
    fun recreatingActivityKeepsCreateOpenWithUnsavedText() {
        launchCreator().use { controller ->
            compose.onNode(hasSetTextAction()).performTextInput("Meet at 5")
            compose.onNode(hasSetTextAction()).assertTextContains("Meet at 5")

            controller.recreate()

            compose.onNode(hasSetTextAction()).assertTextContains("Meet at 5")
        }
    }

    @Test
    fun wifiDraftSurvivesTypeChangesAndRecreationButEndsWhenLeavingCreate() {
        launchCreator().use { controller ->
            node(R.string.type_wifi).performClick()
            node(R.string.network_name).performTextInput("Test network")
            node(R.string.password).performTextInput("test-passphrase")
            node(R.string.type_text).performClick()
            node(R.string.type_wifi).performClick()
            node(R.string.password).assertTextContains("test-passphrase")

            controller.recreate()
            node(R.string.network_name).assertTextContains("Test network")
            node(R.string.password).assertTextContains("test-passphrase")

            node(R.string.scan).performClick()
            node(R.string.create).performClick()
            node(R.string.type_wifi).performClick()
            node(R.string.network_name).assertTextContains("")
            node(R.string.password).assertTextContains("")
        }
    }

    @Test
    fun contactPickedAcrossRecreationAppliesOnlyToTheCurrentDraft() {
        launchCreator().use { controller ->
            val request = controller.get().pickContact()
            val thread = AtomicReference<Thread>()
            controller.recreate().get().returnContact(request) { thread.set(Thread.currentThread()) }
            waitForText("Test contact")
            node(R.string.name).assertTextContains("Test contact")
            assertNotSame(Looper.getMainLooper().thread, checkNotNull(thread.get()))

            node(R.string.scan).performClick()
            node(R.string.create).performClick()
            node(R.string.type_contact).performClick()
            node(R.string.name).assertTextContains("")
            node(R.string.phone_number).assertTextContains("")
        }
    }

    @Test
    fun cancelledContactWithDataDoesNotReadOrReplaceTheDraft() {
        launchCreator().use { controller ->
            val activity = controller.get()
            node(R.string.type_contact).performClick()
            node(R.string.name).performTextInput("Manual name")
            node(R.string.pick_phone_contact).performSemanticsAction(SemanticsActions.OnClick) { click ->
                click()
                click()
            }
            val request = checkNotNull(shadowOf(activity).nextStartedActivityForResult)
            assertNull(shadowOf(activity).nextStartedActivityForResult)
            val thread = AtomicReference<Thread>()
            activity.returnContact(request.requestCode, Activity.RESULT_CANCELED) { thread.set(Thread.currentThread()) }
            node(R.string.name).assertTextContains("Manual name")
            assertNull(thread.get())
        }
    }

    @Test
    fun slowContactCannotOverwriteManualEditsOrDiscardALogo() {
        launchCreator().use { controller ->
            val activity = controller.get()
            val request = activity.pickContact()
            val query = BlockedRead()
            try {
                activity.returnContact(request) { query.block() }
                query.awaitStart()
                scrollTo(R.string.show_appearance).performClick()
                activity.returnLogo(activity.pickLogo(), png(8, 8))
                waitForText(activity.getString(R.string.logo_selected))
                scrollTo(R.string.generate_qr).assertIsNotEnabled()
                scrollTo(R.string.name).performTextReplacement("Manual name")
            } finally {
                query.release()
            }
            node(R.string.phone_number).assertTextContains("")
            node(R.string.name).assertTextContains("Manual name")
            scrollTo(R.string.logo_selected).assertExists()
            scrollTo(R.string.generate_qr).assertIsEnabled()
        }
    }

    @Test
    fun cancellingASlowReadLetsTheUserContinueEvenIfTheProviderIgnoresTheInterrupt() {
        launchCreator().use { controller ->
            val activity = controller.get()
            val query = BlockedRead()
            try {
                activity.returnContact(activity.pickContact()) { query.block() }
                query.awaitStart()
                scrollTo(R.string.generate_qr).assertIsNotEnabled()
                node(android.R.string.cancel).performClick()
                scrollTo(R.string.generate_qr).assertIsEnabled()
                scrollTo(R.string.name).performTextInput("Keep this")
            } finally {
                query.release()
            }
            node(R.string.name).assertTextContains("Keep this")
            node(R.string.phone_number).assertTextContains("")
            node(R.string.contact_pick_failed).assertDoesNotExist()
        }
    }

    @Test
    fun rotationKeepsOneContactReadAndMergesItWithTheCompletedLogo() {
        launchCreator().use { controller ->
            val activity = controller.get()
            val query = BlockedRead()
            try {
                activity.returnContact(activity.pickContact()) { query.block() }
                query.awaitStart()
                scrollTo(R.string.show_appearance).performClick()
                activity.returnLogo(activity.pickLogo(), png(32, 32))
                waitForText(activity.getString(R.string.logo_selected))
                controller.recreate()
                node(R.string.logo_selected).assertExists()
                scrollTo(R.string.generate_qr).assertIsNotEnabled()
                scrollTo(R.string.name)
            } finally {
                query.release()
            }
            waitForText("Test contact")
            node(R.string.phone_number).performScrollTo().assertTextContains("123456")
            scrollTo(R.string.logo_selected).assertExists()
            scrollTo(R.string.generate_qr).assertIsEnabled()
            assertEquals(1, query.starts.get())
        }
    }

    @Test
    fun cancellingANewerLogoPickDiscardsTheOldReadAndKeepsTheOriginalDraft() {
        launchCreator().use { controller ->
            val activity = controller.get()
            compose.onNode(hasSetTextAction()).performTextInput("Original")
            node(R.string.generate_qr).performScrollTo().performClick()
            waitForGeneration()
            node(R.string.edit_qr).performClick()
            node(R.string.show_appearance).performScrollTo().performClick()
            val read = BlockedRead()
            try {
                activity.returnLogo(activity.pickLogo(), png(64, 64)) { read.block() }
                read.awaitStart()
                scrollTo(R.string.generate_qr).assertIsNotEnabled()
                val request = activity.pickLogo()
                assertTrue(activity.activityResultRegistry.dispatchResult(request, Activity.RESULT_CANCELED, null))
            } finally {
                read.release()
            }
            scrollTo(R.string.choose_logo).assertExists()
            node(R.string.pick_image_failed).assertDoesNotExist()
            scrollTo(R.string.generate_qr).assertIsEnabled().performClick()
            waitForGeneration()
            node(R.string.share_qr_code).assertIsEnabled()
        }
    }

    @Test
    fun latePickerResultDoesNotEnterANewEditorAfterSavedStateRestore() {
        val saved = Bundle()
        val requestCode = launchCreator().use { controller ->
            val request = controller.get().pickContact()
            controller.pause().stop().saveInstanceState(saved)
            request
        }
        Robolectric.buildActivity(MainActivity::class.java).setup(saved).use { controller ->
            controller.get().returnContact(requestCode)
            node(R.string.create).performClick()
            node(R.string.type_contact).performClick()
            node(R.string.name).assertTextContains("")
        }
    }

    @Test
    fun selectedLogoSurvivesRecreationAndIsClearedWhenLeavingCreate() {
        launchCreator().use { controller ->
            val activity = controller.get()
            val thread = AtomicReference<Thread>()
            node(R.string.show_appearance).performScrollTo().performClick()
            activity.returnLogo(activity.pickLogo(), png(4096, 1)) { thread.set(Thread.currentThread()) }
            waitForText(activity.getString(R.string.logo_selected))
            assertNotSame(Looper.getMainLooper().thread, checkNotNull(thread.get()))
            node(R.string.logo_selected).assertExists()

            controller.recreate()
            node(R.string.logo_selected).assertExists()

            node(R.string.scan).performClick()
            node(R.string.create).performClick()
            node(R.string.show_appearance).performScrollTo().performClick()
            node(R.string.choose_logo).assertExists()
        }
    }

    @Test
    fun logoDecodeCapsBothDimensionsWithoutUpscalingOrRoundingToZero() {
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        val uri = Uri.parse("content://test/dimensions")
        fun checkLogo(width: Int, height: Int, expectedWidth: Int, expectedHeight: Int) {
            val bytes = png(width, height)
            shadowOf(resolver).registerInputStreamSupplier(uri) { bytes.inputStream() }
            val image = resolver.readLogo(uri)
            assertEquals(expectedWidth, image.width)
            assertEquals(expectedHeight, image.height)
            assertFalse(image.config == Bitmap.Config.HARDWARE)
        }
        checkLogo(3072, 1536, 1024, 512)
        checkLogo(1, 4096, 1, 1024)
        checkLogo(4096, 1, 1024, 1)
        checkLogo(20, 32, 20, 32)
    }

    @Test
    fun renderedLogoKeepsItsProportionsAndCenterInADecodableQr() {
        val text = "Meet at 5"
        val base = QrRenderer.renderPixels(text, QrStyle().parse().getOrThrow(), 512)
        val color = 0xff338899.toInt()
        fun verify(width: Int, height: Int, renderedWidth: Int, renderedHeight: Int) {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(color)
            val image = base.withLogo(bitmap)
            val left = (image.size - renderedWidth) / 2
            val top = (image.size - renderedHeight) / 2
            assertEquals(top * image.size + left, image.pixels.indexOf(color))
            assertEquals((top + renderedHeight - 1) * image.size + left + renderedWidth - 1, image.pixels.lastIndexOf(color))
            assertEquals(renderedWidth * renderedHeight, image.pixels.count { it == color })
            assertEquals(text, decodeQrPixels(image.size, image.size, image.pixels))
        }
        verify(40, 10, 92, 23)
        verify(10, 40, 23, 92)
        verify(48, 48, 92, 92)
        verify(1, 1024, 1, 92)
        assertFalse(base.pixels.contains(color))
    }

    @Test
    fun unreadableSelectionsReportFailuresInCreateAndAllowRetry() {
        launchCreator().use { controller ->
            val activity = controller.get()
            activity.returnContact(activity.pickContact()) { throw SecurityException("Denied") }
            waitForText(activity.getString(R.string.contact_pick_failed))
            node(R.string.pick_phone_contact).performClick()
            activity.returnContact(checkNotNull(shadowOf(activity).nextStartedActivityForResult).requestCode)
            waitForText("Test contact")
            node(R.string.contact_pick_failed).assertDoesNotExist()

            node(R.string.show_appearance).performScrollTo().performClick()
            activity.returnLogo(activity.pickLogo(), byteArrayOf()) { throw FileNotFoundException() }
            waitForText(activity.getString(R.string.pick_image_failed))
            activity.returnLogo(activity.pickLogo(), png(1, 4096))
            waitForText(activity.getString(R.string.logo_selected))
            node(R.string.pick_image_failed).assertDoesNotExist()
            scrollTo(R.string.generate_qr)
            val replacement = activity.pickLogo(R.string.logo_selected)
            activity.returnLogo(replacement, byteArrayOf()) { throw OutOfMemoryError("Synthetic decode") }
            waitForText(activity.getString(R.string.pick_image_failed))
            node(R.string.logo_selected).assertExists()
            node(R.string.scan).performClick()
            node(R.string.pick_image_failed).assertDoesNotExist()
        }
    }

    @Test
    fun draftTextAndWifiPasswordAreAbsentFromActivitySavedState() {
        launchCreator().use { controller ->
            compose.onNode(hasSetTextAction()).performTextInput("private-draft")
            node(R.string.type_wifi).performClick()
            node(R.string.password).performTextInput("test-passphrase")
            node(R.string.password).assertTextContains("test-passphrase")
            val saved = Bundle()
            controller.pause().stop().saveInstanceState(saved)

            val parcel = Parcel.obtain()
            try {
                saved.putString("control", "known-saved-text")
                parcel.writeBundle(saved)
                val data = parcel.marshall().toString(Charsets.ISO_8859_1)
                assertTrue(data.contains("known-saved-text"))
                assertFalse(data.contains("private-draft"))
                assertFalse(data.contains("test-passphrase"))
            } finally {
                parcel.recycle()
            }
        }
    }

    private fun ComponentActivity.showCreator(onShare: suspend (Bitmap) -> Unit) {
        setContent {
            CreatorScreen(
                onShareImage = onShare,
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier,
            )
        }
    }

    private fun waitForGeneration() {
        compose.waitUntil(timeoutMillis = 10_000) {
            shadowOf(Looper.getMainLooper()).idle()
            isEnabled().matches(node(R.string.generate_qr).fetchSemanticsNode())
        }
    }

    private fun SemanticsNodeInteraction.isTruncated(): Boolean {
        val layouts = mutableListOf<TextLayoutResult>()
        performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single().hasVisualOverflow
    }

    private fun waitForText(text: String) {
        compose.waitUntil {
            shadowOf(Looper.getMainLooper()).idle()
            compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private inner class BlockedRead {
        val starts = AtomicInteger()
        private val resume = CountDownLatch(1)

        fun block() {
            check(Thread.currentThread() !== Looper.getMainLooper().thread)
            starts.incrementAndGet()
            try {
                resume.await()
            } catch (_: InterruptedException) {
                // A remote provider can still deliver a result after cancellation.
                resume.await()
            }
        }

        fun awaitStart() {
            compose.waitUntil {
                shadowOf(Looper.getMainLooper()).idle()
                starts.get() != 0
            }
        }

        fun release() = resume.countDown()
    }

    private fun node(@StringRes id: Int) = compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(id))

    private fun scrollTo(@StringRes id: Int) = node(id).also {
        compose.onAllNodes(hasScrollToIndexAction())[0]
            .performScrollToNode(hasText(RuntimeEnvironment.getApplication().getString(id)))
    }

    private fun launchCreator() =
        Robolectric.buildActivity(MainActivity::class.java).setup().apply {
            node(R.string.create).performClick()
        }

    private fun MainActivity.pickContact(): Int {
        node(R.string.type_contact).performClick()
        node(R.string.pick_phone_contact).performClick()
        return checkNotNull(shadowOf(this).nextStartedActivityForResult).requestCode
    }

    private fun MainActivity.returnContact(requestCode: Int, code: Int = Activity.RESULT_OK, onQuery: () -> Unit = {}) {
        Robolectric.setupContentProvider(ContactProvider::class.java, "test.contacts").onQuery = onQuery
        val uri = Uri.parse("content://test.contacts/contact")
        assertTrue(activityResultRegistry.dispatchResult(requestCode, code, Intent().setData(uri)))
    }

    private fun MainActivity.pickLogo(@StringRes label: Int = R.string.choose_logo): Int {
        scrollTo(label).performClick()
        return checkNotNull(shadowOf(this).nextStartedActivityForResult).requestCode
    }

    private fun png(width: Int, height: Int): ByteArray {
        val bytes = ByteArrayOutputStream()
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        check(image.compress(Bitmap.CompressFormat.PNG, 100, bytes))
        return bytes.toByteArray()
    }

    private fun MainActivity.returnLogo(requestCode: Int, png: ByteArray, onOpen: () -> Unit = {}) {
        val uri = Uri.parse("content://test/logo")
        shadowOf(contentResolver).registerInputStreamSupplier(uri) {
            onOpen()
            png.inputStream()
        }
        assertTrue(activityResultRegistry.dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(uri)))
    }

    class ContactProvider : ContentProvider() {
        var onQuery: () -> Unit = {}

        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ) = MatrixCursor(requireNotNull(projection)).apply {
            onQuery()
            addRow(arrayOf("Test contact", "123456"))
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri = error("Read only")
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = error("Read only")
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
            error("Read only")
    }
}
