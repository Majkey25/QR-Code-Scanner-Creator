package com.majkeylab.qrscannercreator

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo

// Run with -PpreviewSmoke=true. This test uses platform instrumentation without extra dependencies.
class PreviewSmoke : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val result = runCatching {
            val launch = Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            var activity = startActivitySync(launch)
            try {
                tap(R.string.create)
                tap(R.string.type_website)
                awaitNode("website label") { it.text?.toString() == targetContext.getString(R.string.website) }
                waitForIdleSync()
                val input = awaitNode("website field") {
                    it.isEditable && it.isEnabled &&
                        it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_SET_TEXT }
                }
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "example.com/menu")
                }
                check(input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                    "Could not enter the address in the website field"
                }
                awaitNode("website value") { it.isEditable && it.text?.contains("example.com/menu") == true }
                tap(R.string.generate_qr)
                awaitNode("generated image") { it.contentDescription?.toString() == targetContext.getString(R.string.qr_preview) }
                awaitNode("normalized website", scroll = true) { it.text?.toString() == "https://example.com/menu" }
                awaitNode("PNG share action", scroll = true) {
                    it.text?.toString() == targetContext.getString(R.string.share_qr_code) && it.isEnabled
                }
                tap(R.string.full_screen)
                val exit = awaitNode("exit full screen") {
                    it.contentDescription?.toString() == targetContext.getString(R.string.exit_full_screen)
                }
                val frame = Rect()
                runOnMainSync { activity.window.decorView.getWindowVisibleDisplayFrame(frame) }
                val bounds = Rect()
                generateSequence(exit) { it.parent }.last().getBoundsInScreen(bounds)
                check(!frame.isEmpty && bounds.contains(frame)) { "Preview bounds $bounds do not cover $frame" }
                val monitor = addMonitor(MainActivity::class.java.name, null, false)
                try {
                    runOnMainSync { activity.recreate() }
                    activity = checkNotNull(waitForMonitorWithTimeout(monitor, 10_000)) {
                        "Preview activity did not return after recreation"
                    }
                } finally {
                    removeMonitor(monitor)
                }
                waitForIdleSync()
                val restored = awaitNode("expanded preview after recreation") {
                    it.contentDescription?.toString() == targetContext.getString(R.string.exit_full_screen)
                }
                click(restored, "exit full screen")
                awaitNode("preview actions", scroll = true) {
                    it.text?.toString() == targetContext.getString(R.string.share_qr_code) && it.isEnabled
                }
            } finally {
                runOnMainSync { activity.finish() }
            }
        }
        finish(
            if (result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Bundle().apply { putString("stream", result.exceptionOrNull()?.toString() ?: "Website preview passed") },
        )
    }

    private fun tap(id: Int) {
        val label = targetContext.getString(id)
        val node = awaitNode(label, scroll = id == R.string.generate_qr || id == R.string.full_screen) {
            it.text?.toString() == label
        }
        click(node, label)
    }

    private fun click(node: AccessibilityNodeInfo, label: String) {
        val button = generateSequence(node) { it.parent }.first { it.isClickable }
        check(button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { "Could not click $label" }
    }

    private fun awaitNode(
        name: String,
        scroll: Boolean = false,
        matches: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + 10_000
        var nextScroll = SystemClock.uptimeMillis() + 500
        while (SystemClock.uptimeMillis() < deadline) {
            val root = uiAutomation?.rootInActiveWindow
            if (root != null && root.packageName?.toString() == targetContext.packageName) {
                val nodes = root.descendants().toList()
                nodes.firstOrNull { it.isVisibleToUser && matches(it) }?.let { return it }
                // Reach controls below the fold on small screens or at large font scales.
                if (scroll && SystemClock.uptimeMillis() >= nextScroll) {
                    nodes.firstOrNull { it.isScrollable }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                    nextScroll = SystemClock.uptimeMillis() + 500
                }
            }
            SystemClock.sleep(80)
        }
        error("Missing $name in QR preview flow")
    }

    private fun AccessibilityNodeInfo.descendants(): Sequence<AccessibilityNodeInfo> = sequence {
        yield(this@descendants)
        for (index in 0 until childCount) getChild(index)?.let { yieldAll(it.descendants()) }
    }
}
