package io.github.tmxia.deepseekr.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionPersistencePolicyTest {
    private fun session(title: String) =
        Session(id = "s1", title = title, createdAt = 1L, updatedAt = 1L, messages = emptyList())

    @Test
    fun clearsDirtyOnlyWhenWrittenSnapshotIsStillCurrent() {
        val current = session("latest")

        assertTrue(shouldClearPersistedDirty(current, current))
    }

    @Test
    fun keepsDirtyWhenSessionChangedDuringWrite() {
        val written = session("old")
        val current = session("latest")

        assertFalse(shouldClearPersistedDirty(current, written))
    }

    @Test
    fun keepsDirtyWhenSessionDeletedDuringWrite() {
        val written = session("old")

        assertFalse(shouldClearPersistedDirty(null, written))
    }
}
