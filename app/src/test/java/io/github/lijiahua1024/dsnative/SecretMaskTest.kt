package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.api.redactSecrets
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretMaskTest {

    @Test
    fun redactsBearerToken() {
        val out = redactSecrets("Authorization: Bearer sk-abcd1234567890")
        assertFalse(out.contains("abcd1234567890"))
        assertTrue(out.contains("Bearer ***"))
    }

    @Test
    fun redactsSkPrefixToken() {
        val out = redactSecrets("key sk-abcdef1234567890 结束")
        assertFalse(out.contains("abcdef1234567890"))
        assertTrue(out.contains("***"))
    }

    @Test
    fun redactsGithubToken() {
        val out = redactSecrets("token ghp_0123456789abcdefgh")
        assertFalse(out.contains("0123456789abcdefgh"))
    }

    @Test
    fun redactsUrlCredentials() {
        val out = redactSecrets("curl https://admin:secretpass123@example.com/repo")
        assertFalse(out.contains("secretpass123"))
        assertTrue(out.contains("https://***:***@"))
    }

    @Test
    fun redactsKeyValueSecret() {
        val out = redactSecrets("api_key=xyz12345678, token: \"abcdefgh123456\"")
        assertFalse(out.contains("xyz12345678"))
        assertFalse(out.contains("abcdefgh123456"))
        assertTrue(out.contains("api_key=***"))
    }

    @Test
    fun leavesPlainTextUntouched() {
        val text = "帮我把这段代码重构一下，注意保持函数签名不变。"
        assertTrue(redactSecrets(text) == text)
    }

    @Test
    fun handlesNullAndBlank() {
        assertTrue(redactSecrets(null).isEmpty())
        assertTrue(redactSecrets("").isEmpty())
    }
}
