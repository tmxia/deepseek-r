package io.github.lijiahua1024.dsnative

import io.github.lijiahua1024.dsnative.data.MemoryStore
import io.github.lijiahua1024.dsnative.data.ProfileBackup
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileBackupTest {

    @After
    fun tearDown() {
        MemoryStore.clear()
    }

    @Test
    fun backupJsonContainsRolesAndMemoriesKeys() {
        val json = ProfileBackup.backupJson()
        assertTrue(json.contains("\"roles\""))
        assertTrue(json.contains("\"memories\""))
        assertTrue(json.contains("\"format_version\""))
    }

    @Test
    fun restoreBlankOrCorruptReturnsEmpty() {
        assertTrue(ProfileBackup.restoreJson(null).isEmpty)
        assertTrue(ProfileBackup.restoreJson("").isEmpty)
        assertTrue(ProfileBackup.restoreJson("not-json {{{").isEmpty)
        val r = ProfileBackup.restoreJson("{\"roles\": [\"broken\"}")
        assertEquals(0, r.totalAdded)
        assertEquals(0, r.totalMerged)
    }

    @Test
    fun restoreLegacyMemoryPackageDoesNotCrash() {
        // 兼容旧的纯记忆备份包（items 键），解析不出有效条目时返回空结果。
        val legacy = """{"format_version":1,"items":[]}"""
        val r = ProfileBackup.restoreJson(legacy)
        assertTrue(r.isEmpty)
    }

    @Test
    fun restoreMergedPackageRecoversMemories() {
        // 回归：合并包的 memories 键必须进入恢复分支（旧实现被 ?:/let 短路，记忆无法恢复）。
        val backup = """{"format_version":1,"roles":[],"memories":[{"id":"m1","text":"偏好中文回答","tags":[],"roleIds":[],"createdAt":1,"updatedAt":1}]}"""
        val r = ProfileBackup.restoreJson(backup)
        assertEquals(1, r.memoryAdded)
        assertTrue(MemoryStore.items.value.any { it.id == "m1" })
    }
}
