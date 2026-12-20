package com.kbtr.aikeyboard

import android.app.Application
import android.content.ComponentCallbacks2
import com.kbtr.aikeyboard.ai.AiCoordinator
import com.kbtr.aikeyboard.ai.OfflineLlamaEngine

class KbtrApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        AiCoordinator.getInstance(this).prewarmOfflineIfNeeded()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (shouldReleaseOfflineModelOnTrim(level)) {
            OfflineLlamaEngine.getInstance(this).releaseAsync()
        }
    }

    companion object {
        @Suppress("DEPRECATION")
        fun shouldReleaseOfflineModelOnTrim(level: Int): Boolean {
            return level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE
        }
    }
}
