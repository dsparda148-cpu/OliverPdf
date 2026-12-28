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
}
