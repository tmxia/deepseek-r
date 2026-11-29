package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.api.ApiBase
import io.github.lijiahua1024.dsnative.api.normalizeOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ApiBaseTest {

    @Test
    fun blankAndNullReturnNull() {
        assertNull(normalizeOrigin(null))
        assertNull(normalizeOrigin(""))
        assertNull(normalizeOrigin("   "))
    }

    @Test
    fun stripsTrailingSlashAndPath() {
        assertEquals("https://api.deepseek.com", normalizeOrigin("https://api.deepseek.com/"))
        assertEquals("https://example.com", normalizeOrigin("https://example.com/v1/chat/completions"))
    }

    @Test
    fun keepsHttpAndPort() {
        assertEquals("http://127.0.0.1:8080", normalizeOrigin("http://127.0.0.1:8080/"))
        assertEquals("https://host:8443", normalizeOrigin("https://host:8443/base?q=1"))
    }

    @Test
    fun bareHostGetsHttpsScheme() {
        assertEquals("https://example.com", normalizeOrigin("example.com"))
    }

    @Test
    fun rejectsNonHttpScheme() {
        assertNull(normalizeOrigin("ftp://example.com"))
        assertNull(normalizeOrigin("https://"))
    }

    @Test
    fun customOriginOverridesDefaultWhenSet() {
        ApiBase.setCustomOrigin("https://custom.example.com/")
        assertEquals("https://custom.example.com", ApiBase.apiOrigin())
        ApiBase.setCustomOrigin(null)
    }
}
