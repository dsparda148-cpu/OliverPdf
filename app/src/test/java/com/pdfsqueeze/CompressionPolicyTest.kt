package com.pdfsqueeze

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompressionPolicyTest {
    @Test fun balancedIsDefaultForMissingOrUnknownProfile() {
        assertEquals(Level.BALANCED, CompressionPolicy.resolveLevel(null))
        assertEquals(Level.BALANCED, CompressionPolicy.resolveLevel("UNKNOWN"))
    }

    @Test fun knownProfilesArePreserved() {
        Level.entries.forEach { level ->
            assertEquals(level, CompressionPolicy.resolveLevel(level.name))
        }
    }

    @Test fun compressedOutputMustBeNonEmptyAndSmaller() {
        assertTrue(CompressionPolicy.shouldUseCompressedOutput(100, 99))
        assertFalse(CompressionPolicy.shouldUseCompressedOutput(100, 100))
        assertFalse(CompressionPolicy.shouldUseCompressedOutput(100, 101))
        assertFalse(CompressionPolicy.shouldUseCompressedOutput(100, 0))
        assertFalse(CompressionPolicy.shouldUseCompressedOutput(0, 1))
    }

    @Test fun percentageSavedHandlesNormalAndZeroSizeInputs() {
        assertEquals(25f, CompressionPolicy.percentageSaved(400, 300), 0.001f)
        assertEquals(0f, CompressionPolicy.percentageSaved(0, 0), 0f)
        assertEquals(0f, CompressionPolicy.percentageSaved(-1, 100), 0f)
    }

    @Test fun inputLimitIsInclusiveAndRejectsInvalidSizes() {
        assertFalse(CompressionPolicy.isInputWithinLimit(0))
        assertFalse(CompressionPolicy.isInputWithinLimit(-1))
        assertTrue(CompressionPolicy.isInputWithinLimit(1))
        assertTrue(CompressionPolicy.isInputWithinLimit(CompressionPolicy.MAX_INPUT_BYTES))
        assertFalse(CompressionPolicy.isInputWithinLimit(CompressionPolicy.MAX_INPUT_BYTES + 1))
    }

    @Test fun decodedImageAllocationIsBoundedAndRejectsInvalidDimensions() {
        assertTrue(CompressionPolicy.isDecodedImageWithinLimit(4000, 3000, 1))
        assertFalse(CompressionPolicy.isDecodedImageWithinLimit(8000, 6000, 1))
        assertTrue(CompressionPolicy.isDecodedImageWithinLimit(8000, 6000, 2))
        assertFalse(CompressionPolicy.isDecodedImageWithinLimit(0, 100, 1))
        assertFalse(CompressionPolicy.isDecodedImageWithinLimit(100, 100, 0))
    }

    @Test fun pageBoundsMustBeFiniteAndHavePositiveArea() {
        assertTrue(CompressionPolicy.isValidPageBounds(0f, 0f, 612f, 792f))
        assertFalse(CompressionPolicy.isValidPageBounds(0f, 0f, 0f, 792f))
        assertFalse(CompressionPolicy.isValidPageBounds(0f, 10f, 612f, 10f))
        assertFalse(CompressionPolicy.isValidPageBounds(Float.NaN, 0f, 1f, 1f))
        assertFalse(CompressionPolicy.isValidPageBounds(0f, 0f, Float.POSITIVE_INFINITY, 1f))
    }

    @Test fun imageRewriteRequiresAtLeastTenPercentSavings() {
        assertTrue(CompressionPolicy.isWorthwhileImageRewrite(1000, 900))
        assertTrue(CompressionPolicy.isWorthwhileImageRewrite(1000, 700))
        assertFalse(CompressionPolicy.isWorthwhileImageRewrite(1000, 901))
        assertFalse(CompressionPolicy.isWorthwhileImageRewrite(1000, 1000))
        assertFalse(CompressionPolicy.isWorthwhileImageRewrite(1000, 0))
        assertFalse(CompressionPolicy.isWorthwhileImageRewrite(0, 1))
    }

    @Test fun engineProgressMapsIntoReservedOverallRange() {
        assertEquals(10, CompressionPolicy.overallCompressionProgress(-10))
        assertEquals(10, CompressionPolicy.overallCompressionProgress(0))
        assertEquals(52, CompressionPolicy.overallCompressionProgress(50))
        assertEquals(95, CompressionPolicy.overallCompressionProgress(100))
        assertEquals(95, CompressionPolicy.overallCompressionProgress(120))
    }

    @Test fun exportProgressIsMonotonicAndClamped() {
        assertEquals(95, CompressionPolicy.exportProgress(0, 100))
        assertEquals(97, CompressionPolicy.exportProgress(50, 100))
        assertEquals(100, CompressionPolicy.exportProgress(100, 100))
        assertEquals(100, CompressionPolicy.exportProgress(200, 100))
        assertEquals(100, CompressionPolicy.exportProgress(0, 0))
    }
}
