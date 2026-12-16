package io.github.tmxia.deepseekr

import io.github.tmxia.deepseekr.api.modelCapabilities
import io.github.tmxia.deepseekr.api.modelSupportsVision
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCapabilitiesTest {

    @Test
    fun flashSupportsVision() {
        assertTrue(modelSupportsVision("deepseek-flash"))
        assertTrue(modelCapabilities("deepseek-flash").supportsTools)
    }

    @Test
    fun proDoesNotSupportVision() {
        assertFalse(modelSupportsVision("deepseek-v4-pro"))
        assertFalse(modelCapabilities("deepseek-v4-pro").supportsVision)
    }

    @Test
    fun proWithDateSuffixStillNoVision() {
        assertFalse(modelSupportsVision("deepseek-v4-pro-0813"))
    }

    @Test
    fun flashWithDateSuffixStillVision() {
        assertTrue(modelSupportsVision("deepseek-flash-1017"))
    }

    @Test
    fun unknownModelKeepsVisionByDefault() {
        assertTrue(modelSupportsVision("some-custom-model"))
    }

    @Test
    fun blankModelIdKeepsVisionByDefault() {
        assertTrue(modelSupportsVision(""))
        assertTrue(modelSupportsVision(null))
    }

    @Test
    fun proKeywordTakesPrecedence() {
        assertFalse(modelSupportsVision("deepseek-pro-flash"))
    }
}
