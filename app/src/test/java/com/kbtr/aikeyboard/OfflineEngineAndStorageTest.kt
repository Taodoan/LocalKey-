package com.kbtr.aikeyboard

import android.content.ComponentCallbacks2
import com.kbtr.aikeyboard.ai.HuggingFaceModelDownloader
import com.kbtr.aikeyboard.ai.IdleActivityThrottle
import com.kbtr.aikeyboard.ai.OfflineLlamaEngine
import com.kbtr.aikeyboard.ai.OfflineModelDiscoveryPolicy
import com.kbtr.aikeyboard.ai.OfflineStorageKind
import com.kbtr.aikeyboard.ai.PromptPair
import com.kbtr.aikeyboard.ai.StoredGgufModel
import com.kbtr.aikeyboard.ai.StreamingTokenThrottle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineEngineAndStorageTest {

    @Test
    fun discoveryPolicyFiltersInvalidCandidatesAndExcludesPartFiles() {
        val validSize = OfflineModelDiscoveryPolicy.MIN_GGUF_SIZE_BYTES + 1L
        assertTrue(OfflineModelDiscoveryPolicy.isValidGgufCandidate("Qwen3-1.7B-Q4_0.gguf", validSize))
        assertTrue(OfflineModelDiscoveryPolicy.isValidGgufCandidate("model.GGUF", validSize))
        assertFalse(OfflineModelDiscoveryPolicy.isValidGgufCandidate("Qwen3-1.7B-Q4_0.gguf.part", validSize))
        assertFalse(OfflineModelDiscoveryPolicy.isValidGgufCandidate("readme.txt", validSize))
        assertFalse(OfflineModelDiscoveryPolicy.isValidGgufCandidate("tiny.gguf", OfflineModelDiscoveryPolicy.MIN_GGUF_SIZE_BYTES))
        assertFalse(OfflineModelDiscoveryPolicy.isValidGgufCandidate("   ", validSize))
    }

    @Test
    fun discoveryPolicyDeduplicatesWithSafOverSharedOverLegacyPrecedence() {
        val size = 500L * 1024L * 1024L
        val legacy = StoredGgufModel(
            uriString = "/data/user/0/com.kbtr.aikeyboard/files/models/Qwen3-1.7B-Q4_0.gguf",
            name = "Qwen3-1.7B-Q4_0.gguf",
            sizeBytes = size,
            kind = OfflineStorageKind.LEGACY_APP_DIR,
            lastModifiedMs = 3000L,
        )
        val shared = StoredGgufModel(
            uriString = "content://media/external/downloads/42",
            name = "qwen3-1.7b-q4_0.gguf",
            sizeBytes = size,
            kind = OfflineStorageKind.SHARED_DOWNLOADS,
            lastModifiedMs = 2000L,
        )
        val saf = StoredGgufModel(
            uriString = "content://com.android.externalstorage.documents/tree/primary%3AModels/document/primary%3AModels%2FQwen3-1.7B-Q4_0.gguf",
            name = "Qwen3-1.7B-Q4_0.gguf",
            sizeBytes = size,
            kind = OfflineStorageKind.SAF_TREE,
            lastModifiedMs = 1000L,
        )

        val dedupAll = OfflineModelDiscoveryPolicy.deduplicateModels(listOf(legacy, shared, saf))
        assertEquals(1, dedupAll.size)
        assertEquals(OfflineStorageKind.SAF_TREE, dedupAll[0].kind)

        val dedupSharedLegacy = OfflineModelDiscoveryPolicy.deduplicateModels(listOf(legacy, shared))
        assertEquals(1, dedupSharedLegacy.size)
        assertEquals(OfflineStorageKind.SHARED_DOWNLOADS, dedupSharedLegacy[0].kind)
    }

    @Test
    fun discoveryPolicyMatchesPresetsAndValidatesGgufMagicBytes() {
        val preset = HuggingFaceModelDownloader.PRESETS.first { it.id == "qwen3-1.7b-q4_0" }
        val models = listOf(
            StoredGgufModel(
                uriString = "content://downloads/1",
                name = "Qwen3-1.7B-Q4_K_M.gguf",
                sizeBytes = 1_100_000_000L,
                kind = OfflineStorageKind.SHARED_DOWNLOADS,
                lastModifiedMs = 100L,
            ),
            StoredGgufModel(
                uriString = "content://saf/2",
                name = "Qwen3-1.7B-Q4_0.gguf",
                sizeBytes = 1_000_000_000L,
                kind = OfflineStorageKind.SAF_TREE,
                lastModifiedMs = 50L,
            ),
        )
        val matched = OfflineModelDiscoveryPolicy.matchPreset(models, preset)
        assertNotNull(matched)
        assertEquals("Qwen3-1.7B-Q4_0.gguf", matched?.name)

        assertTrue(OfflineModelDiscoveryPolicy.isGgufMagicBytes(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte(), 3)))
        assertFalse(OfflineModelDiscoveryPolicy.isGgufMagicBytes(byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4)))
        assertFalse(OfflineModelDiscoveryPolicy.isGgufMagicBytes(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte())))
    }

    @Test
    fun downloaderPresetsContainArmv9Q40Models() {
        val qwen17 = HuggingFaceModelDownloader.PRESETS.find { it.id == "qwen3-1.7b-q4_0" }
        val qwen4b = HuggingFaceModelDownloader.PRESETS.find { it.id == "qwen3-4b-q4_0" }
        assertNotNull(qwen17)
        assertNotNull(qwen4b)
        assertEquals("Q4_0", qwen17?.quantHint)
        assertEquals("Q4_0", qwen4b?.quantHint)
        assertEquals("Qwen3-1.7B-Q4_0.gguf", qwen17?.fallbackFileName)
        assertEquals("Qwen3-4B-Q4_0.gguf", qwen4b?.fallbackFileName)
    }

    @Test
    @Suppress("DEPRECATION")
    fun applicationShouldReleaseOfflineModelOnlyOnCriticalOrCompleteTrim() {
        assertFalse(KbtrApplication.shouldReleaseOfflineModelOnTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
        assertFalse(KbtrApplication.shouldReleaseOfflineModelOnTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertFalse(KbtrApplication.shouldReleaseOfflineModelOnTrim(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
        assertFalse(KbtrApplication.shouldReleaseOfflineModelOnTrim(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))
        assertFalse(KbtrApplication.shouldReleaseOfflineModelOnTrim(ComponentCallbacks2.TRIM_MEMORY_MODERATE))

        assertTrue(KbtrApplication.shouldReleaseOfflineModelOnTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
        assertTrue(KbtrApplication.shouldReleaseOfflineModelOnTrim(ComponentCallbacks2.TRIM_MEMORY_COMPLETE))
        assertTrue(KbtrApplication.shouldReleaseOfflineModelOnTrim(90))
    }

    @Test
    fun buildStartEngineParamsUsesMmapOptionExplicitNoMlockBatch512AndDoubles() {
        val mmapParams = OfflineLlamaEngine.buildStartEngineParams(
            modelUri = "content://saf/model.gguf",
            modelFd = 42,
            contextSize = 512,
            threads = 6,
            useMmap = true,
        )
        assertEquals("content://saf/model.gguf", mmapParams["model"])
        assertEquals(42, mmapParams["model_fd"])
        assertEquals(true, mmapParams["use_mmap"])
        assertEquals(false, mmapParams["use_mlock"])
        assertEquals(512, mmapParams["n_ctx"])
        assertEquals(512, mmapParams["n_batch"])
        assertEquals(6, mmapParams["n_threads"])
        assertEquals(0, mmapParams["n_gpu_layers"])
        assertEquals(false, mmapParams["vocab_only"])
        assertEquals("", mmapParams["lora"])
        assertTrue(mmapParams["lora_scaled"] is Double)
        assertTrue(mmapParams["rope_freq_base"] is Double)
        assertTrue(mmapParams["rope_freq_scale"] is Double)
        assertEquals(1.0, mmapParams["lora_scaled"])
        assertEquals(0.0, mmapParams["rope_freq_base"])
        assertEquals(0.0, mmapParams["rope_freq_scale"])

        val fallbackParams = OfflineLlamaEngine.buildStartEngineParams(
            modelUri = "content://saf/model.gguf",
            modelFd = 43,
            contextSize = 512,
            threads = 6,
            useMmap = false,
        )
        assertEquals(false, fallbackParams["use_mmap"])
        assertEquals(false, fallbackParams["use_mlock"])
    }

    @Test
    fun buildCompletionParamsUsesDoubleGreedyDecodingAndThinkStopToken() {
        val greedy = OfflineLlamaEngine.buildCompletionParams(
            formattedPrompt = "prompt",
            temperature = 0.0,
            maxTokens = 96,
            threads = 6,
            stopOnDoubleNewline = true,
        )
        assertTrue(greedy["temperature"] is Double)
        assertTrue(greedy["top_p"] is Double)
        assertTrue(greedy["min_p"] is Double)
        assertTrue(greedy["penalty_repeat"] is Double)
        assertEquals(0.0, greedy["temperature"])
        assertEquals(1, greedy["top_k"])
        assertEquals(1.0, greedy["top_p"])
        assertEquals(0.0, greedy["min_p"])
        assertEquals(1.0, greedy["penalty_repeat"])
        assertEquals(0, greedy["penalty_last_n"])
        assertEquals(0, greedy["n_probs"])
        assertEquals(96, greedy["n_predict"])
        assertEquals(6, greedy["n_threads"])
        assertEquals(true, greedy["emit_partial_completion"])

        @Suppress("UNCHECKED_CAST")
        val stopList = greedy["stop"] as List<String>
        assertTrue(stopList.contains("</think>"))
        assertTrue(stopList.contains("<|im_end|>"))
        assertTrue(stopList.contains("\n\n"))

        val creative = OfflineLlamaEngine.buildCompletionParams(
            formattedPrompt = "prompt",
            temperature = 0.35,
            maxTokens = 320,
            threads = 6,
            stopOnDoubleNewline = false,
        )
        assertTrue(creative["temperature"] is Double)
        assertEquals(0.35, creative["temperature"])
        assertEquals(0, creative["n_probs"])
        assertFalse(creative.containsKey("top_k"))
        @Suppress("UNCHECKED_CAST")
        val creativeStop = creative["stop"] as List<String>
        assertTrue(creativeStop.contains("</think>"))
        assertFalse(creativeStop.contains("\n\n"))
    }

    @Test
    fun formatPromptKotlinFormatsQwen3ChatMlGemmaAndLlama3Correctly() {
        val pair = PromptPair(systemPrompt = "Sys prompt", userPrompt = "User msg")

        val qwen3 = OfflineLlamaEngine.formatPromptKotlin(pair, "Qwen3-1.7B-Q4_0.gguf")
        assertEquals(
            "<|im_start|>system\nSys prompt<|im_end|>\n<|im_start|>user\nUser msg<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n",
            qwen3,
        )

        val qwen25 = OfflineLlamaEngine.formatPromptKotlin(pair, "qwen2.5-1.5b-instruct-q4_k_m.gguf")
        assertEquals(
            "<|im_start|>system\nSys prompt<|im_end|>\n<|im_start|>user\nUser msg<|im_end|>\n<|im_start|>assistant\n",
            qwen25,
        )

        val gemma = OfflineLlamaEngine.formatPromptKotlin(pair, "gemma-2-2b-it.gguf")
        assertEquals(
            "<start_of_turn>user\nSys prompt\n\nUser msg<end_of_turn>\n<start_of_turn>model\n",
            gemma,
        )

        val llama3 = OfflineLlamaEngine.formatPromptKotlin(pair, "Llama-3.2-1B-Instruct.gguf")
        assertEquals(
            "<|begin_of_text|><|start_header_id|>system<|end_header_id|>\n\nSys prompt<|eot_id|><|start_header_id|>user<|end_header_id|>\n\nUser msg<|eot_id|><|start_header_id|>assistant<|end_header_id|>\n\n",
            llama3,
        )
    }

    @Test
    fun streamingTokenThrottleThrottlesCleansAndResets() {
        val throttle = StreamingTokenThrottle(minIntervalMs = 80L)

        // Pure think block should not emit yet
        assertNull(throttle.onToken("<think>thinking", nowMs = 100L))
        // Closing think without real text still empty after cleaning
        assertNull(throttle.onToken("</think>  ", nowMs = 110L))

        // First real cleaned text emits immediately
        assertEquals("Hello", throttle.onToken("Hello", nowMs = 120L))

        // Within 80ms -> throttled
        assertNull(throttle.onToken(" world", nowMs = 160L))

        // After 80ms with new text -> emits cleaned string
        assertEquals("Hello world!", throttle.onToken("!", nowMs = 205L))

        // Duplicate cleaned text (e.g. trailing stop token) -> suppressed even after 80ms
        assertNull(throttle.onToken("<|im_end|>", nowMs = 300L))

        // Reset clears accumulated buffer and timer, and strips wrapping quotes when complete
        throttle.reset()
        assertEquals("Fresh", throttle.onToken("\"Fresh\"", nowMs = 310L))
    }

    @Test
    fun idleActivityThrottleEnforcesTenSecondIntervalAndSupportsReset() {
        val throttle = IdleActivityThrottle(minIntervalMs = 10_000L)
        assertTrue(throttle.shouldNotify(nowMs = 1_000L))
        assertFalse(throttle.shouldNotify(nowMs = 5_000L))
        assertFalse(throttle.shouldNotify(nowMs = 10_999L))
        assertTrue(throttle.shouldNotify(nowMs = 11_000L))

        throttle.reset()
        assertTrue(throttle.shouldNotify(nowMs = 11_100L))
    }

    @Test
    fun resolveCompletionIdToCancelReturnsNullWhenNoCompletionIsActive() {
        // Even if a model context is prewarmed (contextId != null), activeCompletionId == null must not cancel
        assertNull(OfflineLlamaEngine.resolveCompletionIdToCancel(null))
        assertEquals(77, OfflineLlamaEngine.resolveCompletionIdToCancel(77))
    }
}
