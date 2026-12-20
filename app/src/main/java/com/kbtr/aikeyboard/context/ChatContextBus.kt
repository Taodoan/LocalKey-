package com.kbtr.aikeyboard.context

import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference

object ChatContextBus {
    private val _latestSnapshot = MutableStateFlow<ChatScreenSnapshot?>(null)
    val latestSnapshot: StateFlow<ChatScreenSnapshot?> = _latestSnapshot.asStateFlow()

    private val _isAccessibilityActive = MutableStateFlow(false)
    val isAccessibilityActive: StateFlow<Boolean> = _isAccessibilityActive.asStateFlow()

    private var serviceRef: WeakReference<KbtrAccessibilityService>? = null

    fun attachService(service: KbtrAccessibilityService) {
        serviceRef = WeakReference(service)
        _isAccessibilityActive.value = true
    }

    fun detachService(service: KbtrAccessibilityService) {
        if (serviceRef?.get() === service) {
            serviceRef = null
            _isAccessibilityActive.value = false
        }
    }

    fun publishSnapshot(snapshot: ChatScreenSnapshot) {
        _latestSnapshot.value = snapshot
    }

    fun clearSnapshot() {
        _latestSnapshot.value = null
    }

    fun requestImmediateCapture(): ChatScreenSnapshot? {
        val service = serviceRef?.get() ?: return _latestSnapshot.value
        val fresh = service.captureNow()
        if (fresh != null) {
            _latestSnapshot.value = fresh
            return fresh
        }
        return _latestSnapshot.value
    }

    suspend fun requestSilentScreenshotBitmap(): Result<Bitmap> {
        val service = serviceRef?.get()
            ?: return Result.failure(IllegalStateException("Chưa bật quyền Đọc ngữ cảnh (Accessibility)"))
        return service.takeSilentScreenshotBitmap()
    }
}
