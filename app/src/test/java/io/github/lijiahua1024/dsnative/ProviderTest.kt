package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.api.BUILTIN_PROVIDERS
import io.github.lijiahua1024.dsnative.api.MODEL
import io.github.lijiahua1024.dsnative.api.ProviderId
import io.github.lijiahua1024.dsnative.api.providerDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProviderTest {

    @Test
    fun officialProviderFallsBackToBuiltinModelAndOrigin() {
        val def = providerDef(ProviderId.DEEPSEEK)
        assertEquals(MODEL, def.defaultModel)
        assertNull(def.baseUrl)
    }

    @Test
    fun providerTableHasOfficialThenCustom() {
        assertEquals(ProviderId.DEEPSEEK, BUILTIN_PROVIDERS.first().id)
        assertEquals(ProviderId.CUSTOM, BUILTIN_PROVIDERS.last().id)
    }

    @Test
    fun providerDefRoundTripsById() {
        assertEquals("settingsProviderCustom", providerDef(ProviderId.CUSTOM).labelKey)
        assertEquals("settingsProviderDeepseek", providerDef(ProviderId.DEEPSEEK).labelKey)
    }
}
