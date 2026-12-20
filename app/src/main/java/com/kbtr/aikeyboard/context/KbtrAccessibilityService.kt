package com.kbtr.aikeyboard.context

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class KbtrAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var scanRunnable: Runnable? = null

    private val ignoredPackages = setOf(
        "com.android.systemui",
        "com.google.android.inputmethod.latin",
        "com.android.launcher",
        "com.android.launcher3",
        "com.google.android.apps.nexuslauncher",
        "com.sec.android.app.launcher",
        "com.miui.home",
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        ChatContextBus.attachService(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg in ignoredPackages) return
        // Skip system keyboard overlays so we preserve the underlying chat app's snapshot
        if (pkg.contains("inputmethod", ignoreCase = true) || pkg.contains("keyboard", ignoreCase = true)) {
            if (pkg != packageName) return
        }

        val type = event.eventType
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            type != AccessibilityEvent.TYPE_VIEW_SCROLLED
        ) {
            return
        }

        scanRunnable?.let { handler.removeCallbacks(it) }
        val r = Runnable {
            val snapshot = captureNow()
            if (snapshot != null && snapshot.messages.isNotEmpty()) {
                ChatContextBus.publishSnapshot(snapshot)
            }
        }
        scanRunnable = r
        handler.postDelayed(r, 400L)
    }

    override fun onInterrupt() {
        scanRunnable?.let { handler.removeCallbacks(it) }
    }

    override fun onDestroy() {
        scanRunnable?.let { handler.removeCallbacks(it) }
        ChatContextBus.detachService(this)
        super.onDestroy()
    }

    /**
     * Synchronously inspects the active application window (ignoring the IME window itself)
     * and extracts structured chat bubbles.
     */
    fun captureNow(): ChatScreenSnapshot? {
        val root = findBestChatRootWindow() ?: return null
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg in ignoredPackages) return null

        val dm = resources.displayMetrics
        val rawNodes = mutableListOf<RawScreenNode>()
        try {
            collectNodes(root, rawNodes, depth = 0, maxDepth = 40)
        } finally {
            @Suppress("DEPRECATION")
            try {
                root.recycle()
            } catch (_: Throwable) {
            }
        }

        return ChatScreenExtractor.extractSnapshot(
            packageName = pkg,
            nodes = rawNodes,
            screenWidth = dm.widthPixels,
            screenHeight = dm.heightPixels,
        )
    }

    private fun findBestChatRootWindow(): AccessibilityNodeInfo? {
        // First try interactive windows to skip the keyboard overlay window and pick the real app window
        val winList = try {
            windows
        } catch (_: Throwable) {
            null
        }
        if (!winList.isNullOrEmpty()) {
            val appWindow = winList.firstOrNull { w ->
                w.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION &&
                    w.root != null &&
                    w.root.packageName?.toString() !in ignoredPackages
            }
            if (appWindow?.root != null) return appWindow.root
        }
        return rootInActiveWindow
    }

    private fun collectNodes(
        node: AccessibilityNodeInfo?,
        out: MutableList<RawScreenNode>,
        depth: Int,
        maxDepth: Int,
    ): Boolean {
        if (node == null || depth > maxDepth || !node.isVisibleToUser) return false

        var anyChildHasText = false
        val childCount = node.childCount
        for (i in 0 until childCount) {
            val child = node.getChild(i) ?: continue
            val childHadText = collectNodes(child, out, depth + 1, maxDepth)
            if (childHadText) anyChildHasText = true
            @Suppress("DEPRECATION")
            try {
                child.recycle()
            } catch (_: Throwable) {
            }
        }

        val clsName = node.className?.toString().orEmpty()
        val isIconOrButton = clsName.contains("Button", ignoreCase = true) ||
            clsName.contains("ImageView", ignoreCase = true) ||
            clsName.contains("Tab", ignoreCase = true)
        val ownText = node.text?.toString()?.trim().orEmpty()
        val textValue = if (ownText.isNotEmpty()) {
            ownText
        } else if (!isIconOrButton) {
            node.contentDescription?.toString()?.trim().orEmpty()
        } else {
            ""
        }
        val hasOwnText = textValue.isNotEmpty()
        if (hasOwnText) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            out.add(
                RawScreenNode(
                    text = textValue,
                    left = rect.left,
                    top = rect.top,
                    right = rect.right,
                    bottom = rect.bottom,
                    isEditable = node.isEditable || clsName.contains("EditText"),
                    className = clsName,
                    hasTextChildren = anyChildHasText,
                ),
            )
        } else if (node.isEditable || clsName.contains("EditText")) {
            // Preserve empty EditText bounds so ChatScreenExtractor knows where the input bar starts
            val rect = Rect()
            node.getBoundsInScreen(rect)
            out.add(
                RawScreenNode(
                    text = "",
                    left = rect.left,
                    top = rect.top,
                    right = rect.right,
                    bottom = rect.bottom,
                    isEditable = true,
                    className = clsName,
                    hasTextChildren = false,
                ),
            )
        }
        return hasOwnText || anyChildHasText
    }

    /**
     * Takes a silent in-RAM screenshot on Android 11+ (no file saved to Gallery) for Vision/OCR fallback
     * when chat apps block accessibility text nodes.
     */
    suspend fun takeSilentScreenshotBitmap(): Result<Bitmap> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return Result.failure(UnsupportedOperationException("Chụp màn hình ngầm chỉ hỗ trợ Android 11 trở lên"))
        }
        return suspendCancellableCoroutine { cont ->
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val buffer = screenshot.hardwareBuffer
                        try {
                            val colorSpace = screenshot.colorSpace
                            val hwBitmap = Bitmap.wrapHardwareBuffer(buffer, colorSpace)
                            if (hwBitmap == null) {
                                if (cont.isActive) {
                                    cont.resume(Result.failure(IllegalStateException("Không thể đọc ảnh màn hình")))
                                }
                                return
                            }
                            val softBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                            hwBitmap.recycle()
                            if (cont.isActive) {
                                cont.resume(Result.success(softBitmap))
                            }
                        } catch (t: Throwable) {
                            if (cont.isActive) {
                                cont.resume(Result.failure(t))
                            }
                        } finally {
                            buffer.close()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        if (cont.isActive) {
                            cont.resume(Result.failure(IllegalStateException("Không thể chụp ảnh màn hình (mã lỗi $errorCode)")))
                        }
                    }
                },
            )
        }
    }
}
