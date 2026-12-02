package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.api.CustomRole
import io.github.lijiahua1024.dsnative.api.GENERAL_ROLE_ID
import io.github.lijiahua1024.dsnative.api.customRoleSnapshot
import io.github.lijiahua1024.dsnative.api.isKnownRoleId
import io.github.lijiahua1024.dsnative.api.resolveRole
import io.github.lijiahua1024.dsnative.data.mergeCustomRoles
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

    @Test
    fun mergeRolesAddsAndUpdates() {
        val existing = listOf(CustomRole("a", "旧名", "旧指令", 1, 1))
        val incoming = listOf(
            CustomRole("a", "新名", "新指令", 2, 2),
            CustomRole("b", "新增", "指令", 3, 3),
        )
        val (mergedList, result) = mergeCustomRoles(existing, incoming, 100)
        assertEquals(1, result.merged)
        assertEquals(1, result.added)
        assertEquals(2, mergedList.size)
        val a = mergedList.first { it.id == "a" }
        assertEquals("新名", a.name)
        assertEquals(100, a.updatedAt)
    }

    @Test
    fun mergeKeepsLocalOnlyRoles() {
        val existing = listOf(CustomRole("local", "本地", "", 1, 1))
        val incoming = listOf(CustomRole("x", "外部", "", 2, 2))
        val (list, result) = mergeCustomRoles(existing, incoming, 100)
        assertTrue(list.any { it.id == "local" })
        assertEquals(1, result.added)
        assertEquals(0, result.merged)
    }
}
