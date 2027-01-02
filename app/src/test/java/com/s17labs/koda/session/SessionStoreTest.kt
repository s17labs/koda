package com.s17labs.koda.session

import com.s17labs.koda.model.OpenFile
import com.s17labs.koda.model.SessionState
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SessionStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun store(prefs: MemoryPrefsStore = MemoryPrefsStore()) =
        SessionStore(tmp.newFolder(), prefs) to prefs

    @Test
    fun saveAndLoad_roundTripKeepsEditsAndActiveTab() {
        val (store, _) = store()
        val files = listOf(
            OpenFile(id = "a", name = "notes.txt", path = "content://doc/1", content = "saved", originalContent = "saved", isNew = false),
            OpenFile(id = "b", name = "draft.md", path = "content://doc/2", content = "edited | text", originalContent = "# Draft", isModified = true, isNew = false)
        )
        assertTrue(store.saveSession(SessionState(files, 1)).ok)
        val loaded = store.loadSession()
        assertNotNull(loaded)
        assertEquals(1, loaded!!.activeIndex)
        assertEquals(listOf("notes.txt", "draft.md"), loaded.files.map { it.name })
        assertEquals("edited | text", loaded.files[1].content)
        assertEquals("# Draft", loaded.files[1].originalContent)
        assertTrue(loaded.files[1].isModified)
        assertTrue(loaded.hasUnsavedChanges)
    }

    @Test
    fun migrate_movesLegacyPrefsIntoFilesAndClearsBlobs() {
        val prefs = MemoryPrefsStore()
        val store = SessionStore(tmp.newFolder(), prefs)
        val session = SessionState(
            listOf(
                OpenFile(
                    name = "notes.txt",
                    path = "content://doc/9",
                    content = "hello | world",
                    originalContent = "hello",
                    isModified = true,
                    isNew = false
                )
            ),
            0
        )
        prefs.putString(SessionStore.KEY_LEGACY_SESSION, session.serialize())
        prefs.putString(
            SessionStore.KEY_LEGACY_LAST,
            OpenFile(name = "last.txt", path = "content://doc/3", content = "cached", originalContent = "cached", isNew = false).toJson()
        )

        assertTrue(store.migrateIfNeeded().ok)
        assertNull(prefs.getString(SessionStore.KEY_LEGACY_SESSION))
        assertNull(prefs.getString(SessionStore.KEY_LEGACY_LAST))
        assertTrue(prefs.getBoolean(SessionStore.KEY_MIGRATED, false))

        val restored = store.loadSession()
        assertNotNull(restored)
        assertEquals("hello | world", restored!!.files[0].content)
        assertTrue(restored.files[0].isModified)

        val last = store.loadLastFile()
        assertNotNull(last)
        assertEquals("last.txt", last!!.name)
        assertEquals("content://doc/3", last.path)
        assertNull(last.unsavedContent)
    }

    @Test
    fun migrate_keepsUnsavedLegacyLastFile() {
        val prefs = MemoryPrefsStore()
        val store = SessionStore(tmp.newFolder(), prefs)
        prefs.putString(
            SessionStore.KEY_LEGACY_LAST,
            OpenFile(
                name = "draft.txt",
                path = "content://doc/4",
                content = "unsaved",
                originalContent = "saved",
                isModified = true,
                isNew = false
            ).toJson()
        )
        assertTrue(store.migrateIfNeeded().ok)
        val last = store.loadLastFile()
        assertEquals("unsaved", last!!.unsavedContent)
        assertEquals("saved", last.originalContent)
        assertTrue(last.hasUnsavedChanges)
    }

    @Test
    fun migrate_isIdempotent() {
        val prefs = MemoryPrefsStore()
        val store = SessionStore(tmp.newFolder(), prefs)
        prefs.putString(
            SessionStore.KEY_LEGACY_SESSION,
            SessionState(listOf(OpenFile(name = "a.txt", content = "one", originalContent = "one")), 0).serialize()
        )
        assertTrue(store.migrateIfNeeded().ok)
        prefs.putString(SessionStore.KEY_LEGACY_SESSION, "should-not-be-read")
        assertTrue(store.migrateIfNeeded().ok)
        assertEquals("one", store.loadSession()!!.files[0].content)
    }

    @Test
    fun clearSession_removesPersistedTabs() {
        val (store, _) = store()
        store.saveSession(SessionState(listOf(OpenFile(name = "a.txt", content = "x")), 0))
        assertNotNull(store.loadSession())
        assertTrue(store.clearSession().ok)
        assertNull(store.loadSession())
    }
}
