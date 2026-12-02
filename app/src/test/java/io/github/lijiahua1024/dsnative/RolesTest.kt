package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.api.CustomRole
import io.github.lijiahua1024.dsnative.api.GENERAL_ROLE_ID
import io.github.lijiahua1024.dsnative.api.customRoleSnapshot
import io.github.lijiahua1024.dsnative.api.isKnownRoleId
import io.github.lijiahua1024.dsnative.api.resolveRole
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RolesTest {

    @After
    fun tearDown() {
        customRoleSnapshot = emptyList()
    }

    @Test
    fun resolveBuiltinRole() {
        val r = resolveRole("coder")
        assertFalse(r.custom)
        assertEquals("coder", r.id)
        assertTrue(r.directive.isNotBlank())
    }

    @Test
    fun resolveCustomRoleFromSnapshot() {
        customRoleSnapshot = listOf(CustomRole("x1", "投资助手", "专注估值", 1, 1))
        val r = resolveRole("x1")
        assertTrue(r.custom)
        assertEquals("投资助手", r.labelZh)
        assertEquals("投资助手", r.labelEn)
        assertEquals("专注估值", r.directive)
    }

    @Test
    fun unknownRoleFallsBackToGeneral() {
        val r = resolveRole("ghost")
        assertEquals(GENERAL_ROLE_ID, r.id)
        assertTrue(r.directive.isBlank())
        assertFalse(r.custom)
    }

    @Test
    fun knownRoleIdCoversBuiltinAndCustom() {
        assertTrue(isKnownRoleId("general"))
        assertFalse(isKnownRoleId("ghost"))
        customRoleSnapshot = listOf(CustomRole("x1", "投资助手", "", 1, 1))
        assertTrue(isKnownRoleId("x1"))
        assertFalse(isKnownRoleId("ghost"))
    }
}
