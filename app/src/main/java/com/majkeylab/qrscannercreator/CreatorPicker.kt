package com.majkeylab.qrscannercreator

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.retain.RetainedEffect
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible

// Keep one read across rotation. Only the current composition may apply its result.
@Composable
internal fun <T : Any> rememberCreatorPicker(read: (Uri) -> T, apply: (T) -> Unit): CreatorPicker<T> {
    val scope = retain { CoroutineScope(SupervisorJob() + Dispatchers.IO) }
    RetainedEffect(scope) { onRetire { scope.cancel() } }
    val picker = retain { CreatorPicker(scope, read) }
    val request = picker.pending ?: return picker
    LaunchedEffect(request) {
        val result = request.await()
        if (picker.pending === request) {
            picker.finish(failed = result == null)
            if (result != null) apply(result)
        }
    }
    return picker
}

internal class CreatorPicker<T : Any>(
    private val scope: CoroutineScope,
    private val read: (Uri) -> T,
) {
    private var launched = false
    var pending by mutableStateOf<Deferred<T?>?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    fun launch(open: () -> Unit) {
        if (launched) return
        cancel()
        launched = true
        busy = true
        try {
            open()
        } catch (_: ActivityNotFoundException) {
            finish(failed = true)
        } catch (_: SecurityException) {
            finish(failed = true)
        }
    }

    fun receive(uri: Uri?, cancelled: Boolean = uri == null) {
        if (!launched) return
        launched = false
        if (!busy) return
        if (cancelled || uri == null) {
            finish(failed = !cancelled)
            return
        }
        pending = scope.async {
            try {
                runInterruptible { read(uri) }
            } catch (_: Exception) {
                ensureActive()
                null
            } catch (_: OutOfMemoryError) {
                // A decoder can fail to allocate even with bounded output dimensions.
                null
            }
        }
    }

    fun cancel() {
        // An external picker still owns its callback until it returns.
        pending?.cancel()
        pending = null
        busy = false
        failed = false
    }

    fun finish(failed: Boolean) {
        launched = false
        pending = null
        busy = false
        this.failed = failed
    }
}

internal data class PickedPhone(val name: String, val number: String)

internal fun ContentResolver.readPhone(uri: Uri): PickedPhone {
    val projection = arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER)
    return checkNotNull(query(uri, projection, null, null, null)).use { cursor ->
        check(cursor.moveToFirst())
        val name = cursor.getString(cursor.getColumnIndexOrThrow(Phone.DISPLAY_NAME)).orEmpty()
        val number = cursor.getString(cursor.getColumnIndexOrThrow(Phone.NUMBER)).orEmpty()
        check(number.isNotBlank())
        PickedPhone(name, number)
    }
}

private const val MAX_LOGO_DIMENSION = 1024

internal fun ContentResolver.readLogo(uri: Uri): Bitmap = readQrImage(uri, MAX_LOGO_DIMENSION)
