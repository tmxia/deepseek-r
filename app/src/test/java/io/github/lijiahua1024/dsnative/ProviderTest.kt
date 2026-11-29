package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.api.BUILTIN_MODELS
import io.github.lijiahua1024.dsnative.api.MODEL
import io.github.lijiahua1024.dsnative.api.builtinModel
import io.github.lijiahua1024.dsnative.api.builtinModelByModelId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProviderTest {

    @Test
    fun builtinModelsListFlashFirstThenPro() {
        assertEquals("flash", BUILTIN_MODELS.first().id)
        assertEquals(MODEL, BUILTIN_MODELS.first().modelId)
        assertEquals("pro", BUILTIN_MODELS.last().id)
        assertEquals("deepseek-v4-pro", BUILTIN_MODELS.last().modelId)
    }

    @Test
    fun builtinModelLookupById() {
        assertEquals("modelPro", builtinModel("pro")?.labelKey)
        assertNull(builtinModel("gemini"))
    }

    @Test
    fun builtinModelByModelIdRoundTrips() {
        assertEquals("flash", builtinModelByModelId(MODEL)?.id)
        assertEquals("pro", builtinModelByModelId("deepseek-v4-pro")?.id)
        assertNull(builtinModelByModelId("deepseek-chat"))
    }
}
