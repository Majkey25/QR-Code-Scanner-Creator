package com.majkeylab.qrscannercreator

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

// Scans can contain passwords. Keep the current result across rotation, outside saved state.
internal class ScanSession : ViewModel() {
    var result by mutableStateOf<ScanResult?>(null)
        private set

    // Kept only while the user can still undo.
    var cleared by mutableStateOf<ScanResult?>(null)
        private set

    fun show(scan: ScanResult) {
        result = scan
        cleared = null
    }

    fun clear() {
        // A second tap in the same frame must not discard the result kept for undo.
        cleared = result ?: return
        result = null
    }

    fun undoClear() {
        show(cleared ?: return)
    }

    fun forgetCleared() {
        cleared = null
    }
}

class MainActivity : ComponentActivity() {
    private val session by viewModels<ScanSession>()
    private var actionNotice by mutableStateOf<String?>(null)
    private var actionError by mutableStateOf<String?>(null)

    private val scannerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data?.getStringExtra(ScannerActivity.EXTRA_RESULT)?.let { raw ->
                    session.show(parseScanResult(raw))
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch { QrRenderer.pruneExpiredShares(applicationContext) }
        setContent {
            QrApp(
                scanResult = session.result,
                clearedResult = session.cleared,
                actionNotice = actionNotice,
                actionError = actionError,
                onScan = {
                    clearFeedback()
                    scannerLauncher.launch(Intent(this, ScannerActivity::class.java))
                },
                onClear = {
                    clearFeedback()
                    session.clear()
                },
                onUndoClear = session::undoClear,
                onUndoExpired = session::forgetCleared,
                onPerformAction = ::performAction,
                onCopy = { value, sensitive ->
                    clearFeedback()
                    runCatching { copyQrContent(value, sensitive) }
                        .onSuccess { actionNotice = getString(R.string.copied) }
                        .onFailure { actionError = getString(R.string.action_failed) }
                },
                onShareText = { value ->
                    clearFeedback()
                    runCatching { DeviceActions.shareText(this, value) }
                        .onFailure { actionError = getString(R.string.action_failed) }
                },
                onShareImage = { image ->
                    QrRenderer.share(this, image)
                },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        PremiumController.refresh(this)
    }

    private fun clearFeedback() {
        actionError = null
        actionNotice = null
    }

    private fun performAction(result: ScanResult) {
        clearFeedback()
        DeviceActions.perform(this, result)
            .onSuccess { outcome ->
                actionNotice =
                    when {
                        outcome == ActionOutcome.COPIED -> getString(R.string.copied)
                        result !is ScanResult.Wifi -> null
                        outcome == ActionOutcome.WIFI_SETTINGS -> getString(R.string.wifi_manual)
                        else -> getString(R.string.wifi_ready)
                    }
            }
            .onFailure { actionError = getString(R.string.action_failed) }
    }
}
