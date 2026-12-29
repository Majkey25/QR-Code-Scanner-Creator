package com.majkeylab.qrscannercreator

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import androidx.camera.view.PreviewView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.core.view.allViews
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.util.concurrent.CountDownLatch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
@Config(sdk = [29])
class ScannerActivityTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @After
    fun finishComposeTeardown() {
        // Drain disposal work before Robolectric resets the main looper between activities.
        shadowOf(Looper.getMainLooper()).runUntilEmpty()
    }

    @Test
    fun grantInSettingsShowsPreviewWithoutPrompting() {
        verifySettingsChange(initiallyGranted = false)
    }

    @Test
    fun revocationInSettingsRemovesPreviewWithoutPrompting() {
        verifySettingsChange(initiallyGranted = true)
    }

    @Test
    fun manualEntryStopsPreviewUntilDismissed() {
        launchScanner().use { controller ->
            val activity = controller.get()
            assertTrue(activity.hasPreview())
            compose.onNodeWithText(activity.getString(R.string.enter_content_manually))
                .performSemanticsAction(SemanticsActions.OnClick) { click ->
                    click()
                    activity.onCameraResult("queued frame")
                }
            compose.onNode(hasSetTextAction()).assertExists()
            assertFalse(activity.hasPreview())
            assertFalse(activity.isFinishing)

            compose.onNodeWithText(activity.getString(R.string.close)).performClick()
            assertTrue(activity.hasPreview())
            activity.onCameraResult("new scan")
            activity.assertResult("new scan")
        }
    }

    @Test
    fun grantingCameraWhileEditingPreservesManualResult() {
        launchScanner(cameraGranted = false).use { controller ->
            val activity = controller.get()
            compose.onNodeWithText(activity.getString(R.string.enter_content_manually)).performClick()
            compose.onNode(hasSetTextAction()).performTextInput("typed content")
            controller.pause().stop()
            setCameraPermission(true)
            controller.restart().start().resume().visible()
            assertFalse(activity.hasPreview())
            activity.onCameraResult("unrelated frame")

            compose.onNodeWithText(activity.getString(R.string.use_content)).performClick()
            activity.assertResult("typed content")
        }
    }

    @Test
    fun recreatingScannerWhileEditingKeepsCameraOffAndRestoresText() {
        launchScanner().use { controller ->
            compose.onNodeWithText(controller.get().getString(R.string.enter_content_manually)).performClick()
            compose.onNode(hasSetTextAction()).performTextInput("draft")
            val activity = controller.recreate().get()
            assertFalse(activity.hasPreview())
            compose.onNodeWithText(activity.getString(R.string.use_content)).performClick()
            activity.assertResult("draft")
        }
    }

    @Test
    fun galleryOpensOnceAndRestoresPreviewOnCancellation() {
        launchScanner().use { controller ->
            val activity = controller.get()
            compose.onNodeWithText(activity.getString(R.string.scan_from_gallery))
                .performSemanticsAction(SemanticsActions.OnClick) { click ->
                    click()
                    click()
                    activity.onCameraResult("queued frame")
                }
            val request = checkNotNull(shadowOf(activity).nextStartedActivityForResult)
            assertNull(shadowOf(activity).nextStartedActivityForResult)
            assertFalse(activity.hasPreview())
            assertFalse(activity.isFinishing)
            controller.pause()
            activity.activityResultRegistry.dispatchResult(request.requestCode, Activity.RESULT_CANCELED, null)
            controller.resume().visible()
            assertTrue(activity.hasPreview())
            assertFalse(activity.isFinishing)
        }
    }

    @Test
    fun recreatedScannerWaitsForPickerAndRecoversFromUnreadableImage() {
        verifyGalleryRecovery(FileNotFoundException())
    }

    @Test
    fun scannerResumesWhenGalleryImageCannotBeAllocated() {
        verifyGalleryRecovery(OutOfMemoryError("Synthetic decode"))
    }

    private fun verifyGalleryRecovery(failure: Throwable) {
        launchScanner().use { controller ->
            val original = controller.get()
            compose.onNodeWithText(original.getString(R.string.scan_from_gallery)).performClick()
            val request = checkNotNull(shadowOf(original).nextStartedActivityForResult)
            val activity = controller.recreate().get()
            assertFalse(activity.hasPreview())
            val uri = Uri.parse("content://test/missing")
            shadowOf(activity.contentResolver).registerInputStreamSupplier(uri) { throw failure }
            activity.activityResultRegistry.dispatchResult(request.requestCode, Activity.RESULT_OK, Intent().setData(uri))
            compose.waitUntil {
                shadowOf(Looper.getMainLooper()).idle()
                activity.hasPreview()
            }
            compose.onNodeWithText(activity.getString(R.string.image_scan_failed)).assertExists()
            assertFalse(activity.isFinishing)
        }
    }

    @Test
    fun selectedImageWinsOverCameraWhenReturningFromGallery() {
        launchScanner().use { controller ->
            val activity = controller.get()
            val uri = Uri.parse("content://test/image")
            val image = QrRenderer.renderPixels("gallery QR", QrStyle().parse().getOrThrow(), 256)
            val png = ByteArrayOutputStream()
            check(image.toBitmap().compress(Bitmap.CompressFormat.PNG, 100, png))
            val allowRead = CountDownLatch(1)
            shadowOf(activity.contentResolver).registerInputStreamSupplier(uri) {
                allowRead.await()
                png.toByteArray().inputStream()
            }
            compose.onNodeWithText(activity.getString(R.string.scan_from_gallery)).performClick()
            val request = checkNotNull(shadowOf(activity).nextStartedActivityForResult)
            controller.pause()
            try {
                activity.activityResultRegistry.dispatchResult(request.requestCode, Activity.RESULT_OK, Intent().setData(uri))
                controller.resume().visible()
                assertFalse(activity.hasPreview())
                activity.onCameraResult("unrelated frame")
                assertFalse(activity.isFinishing)
            } finally {
                allowRead.countDown()
            }
            compose.waitUntil {
                shadowOf(Looper.getMainLooper()).idle()
                activity.isFinishing
            }
            activity.assertResult("gallery QR")
        }
    }

    private fun ScannerActivity.assertResult(expected: String) {
        assertEquals(Activity.RESULT_OK, shadowOf(this).resultCode)
        assertEquals(expected, shadowOf(this).resultIntent.getStringExtra(ScannerActivity.EXTRA_RESULT))
    }

    private fun ScannerActivity.hasPreview(): Boolean =
        compose.runOnIdle { window.decorView.allViews.any { it is PreviewView } }

    private fun launchScanner(cameraGranted: Boolean = true) =
        Robolectric.buildActivity(ScannerActivity::class.java).apply {
            setCameraPermission(cameraGranted)
            setup()
        }

    private fun setCameraPermission(granted: Boolean) {
        val app = shadowOf(RuntimeEnvironment.getApplication())
        if (granted) {
            app.grantPermissions(Manifest.permission.CAMERA)
        } else {
            app.denyPermissions(Manifest.permission.CAMERA)
        }
    }

    private fun verifySettingsChange(initiallyGranted: Boolean) {
        launchScanner(initiallyGranted).use { controller ->
            val activity = controller.get()
            assertEquals(initiallyGranted, activity.hasPreview())
            controller.pause()
            activity.onCameraResult("paused frame")
            assertFalse(activity.isFinishing)
            controller.stop()
            setCameraPermission(!initiallyGranted)
            controller.restart().start().resume().visible()
            assertEquals(!initiallyGranted, activity.hasPreview())
            assertNull(shadowOf(activity).lastRequestedPermission)
            if (initiallyGranted) {
                activity.onCameraResult("revoked frame")
                assertFalse(activity.isFinishing)
            }
        }
    }
}
