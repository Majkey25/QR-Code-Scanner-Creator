package com.majkeylab.qrscannercreator

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {
    private var scanResult by mutableStateOf<ScanResult?>(null)
    private var scanError by mutableStateOf<String?>(null)
    private var actionNotice by mutableStateOf<String?>(null)
    private var actionError by mutableStateOf<String?>(null)

    private val scannerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data?.getStringExtra(ScannerActivity.EXTRA_RESULT)?.let { raw ->
                    scanResult = parseScanResult(raw)
                    scanError = null
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            QrApp(
                scanResult = scanResult,
                scanError = scanError,
                actionNotice = actionNotice,
                actionError = actionError,
                onScan = {
                    scanError = null
                    actionError = null
                    scannerLauncher.launch(Intent(this, ScannerActivity::class.java))
                },
                onPerformAction = ::performAction,
                onCopy = { performAction(ScanResult.Text(it)) },
                onShareText = { DeviceActions.shareText(this, it) },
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

    private fun performAction(result: ScanResult) {
        actionError = null
        actionNotice = null
        DeviceActions.perform(this, result)
            .onSuccess { outcome ->
                actionNotice =
                    when {
                        outcome == ActionOutcome.COPIED -> getString(R.string.copied)
                        result !is ScanResult.Wifi -> null
                        outcome == ActionOutcome.WIFI_PASSWORD_COPIED ->
                            getString(R.string.wifi_password_copied)
                        else -> getString(R.string.wifi_ready)
                    }
            }
            .onFailure { actionError = getString(R.string.action_failed) }
    }
}
