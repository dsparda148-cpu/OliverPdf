package com.pdfsqueeze

/**
 * Small, deterministic decisions shared by the worker and unit tests.
 * Keeping these rules outside Android/WorkManager makes safety behaviour testable.
 */
object CompressionPolicy {
    const val MAX_INPUT_BYTES = 2L * 1024L * 1024L * 1024L

    fun resolveLevel(value: String?): Level =
        runCatching { Level.valueOf(value ?: Level.BALANCED.name) }
            .getOrDefault(Level.BALANCED)

    fun shouldUseCompressedOutput(originalBytes: Long, candidateBytes: Long): Boolean =
        originalBytes > 0L && candidateBytes > 0L && candidateBytes < originalBytes

    fun percentageSaved(originalBytes: Long, finalBytes: Long): Float {
        if (originalBytes <= 0L) return 0f
        return ((originalBytes - finalBytes) * 100.0 / originalBytes).toFloat()
    }

    fun isInputWithinLimit(bytes: Long): Boolean =
        bytes in 1L..MAX_INPUT_BYTES
}
