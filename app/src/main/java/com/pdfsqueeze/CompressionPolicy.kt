package com.pdfsqueeze

/**
 * Small, deterministic decisions shared by the worker and unit tests.
 * Keeping these rules outside Android/WorkManager makes safety behaviour testable.
 */
object CompressionPolicy {
    const val MAX_INPUT_BYTES = 2L * 1024L * 1024L * 1024L
    const val MAX_DECODED_IMAGE_PIXELS = 12_000_000L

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

    /** Bound bitmap allocation after applying the decoder's power-of-two sample size. */
    fun isDecodedImageWithinLimit(width: Int, height: Int, sample: Int): Boolean {
        if (width <= 0 || height <= 0 || sample <= 0) return false
        val divisor = sample.toLong() * sample.toLong()
        return (width.toLong() * height.toLong()) / divisor <= MAX_DECODED_IMAGE_PIXELS
    }

    fun isValidPageBounds(x0: Float, y0: Float, x1: Float, y1: Float): Boolean =
        x0.isFinite() && y0.isFinite() && x1.isFinite() && y1.isFinite() &&
            x0 < x1 && y0 < y1

    /** Require at least a 10% byte reduction before replacing an embedded image. */
    fun isWorthwhileImageRewrite(originalBytes: Int, replacementBytes: Int): Boolean =
        originalBytes > 0 && replacementBytes > 0 &&
            replacementBytes.toLong() * 100L <= originalBytes.toLong() * 90L

    /** Reserve the first 10% for input staging and the final 5% for export. */
    fun overallCompressionProgress(enginePercent: Int): Int =
        10 + enginePercent.coerceIn(0, 100) * 85 / 100

    fun exportProgress(bytesCopied: Long, totalBytes: Long): Int {
        if (totalBytes <= 0L) return 100
        val fraction = (bytesCopied.coerceAtLeast(0L) * 5L / totalBytes).toInt()
        return 95 + fraction.coerceIn(0, 5)
    }
}
