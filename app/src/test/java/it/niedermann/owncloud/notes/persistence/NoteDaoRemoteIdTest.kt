/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package it.niedermann.owncloud.notes.persistence

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import it.niedermann.owncloud.notes.persistence.entity.Account
import it.niedermann.owncloud.notes.persistence.entity.Note
import it.niedermann.owncloud.notes.shared.model.Capabilities
import it.niedermann.owncloud.notes.shared.model.DBStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NoteDaoRemoteIdTest {

    private lateinit var db: NotesDatabase
    private lateinit var testThread: Thread
    private var accountId = 0L
    private var onNextTransaction: (() -> Unit)? = null

    @Before
    fun setUp() {
        testThread = Thread.currentThread()
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), NotesDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryCallback({ sql, _ -> runPendingAction(sql) }, { it.run() })
            .build()
        accountId = db.accountDao.insert(Account("https://example.org", "test", "test", null, Capabilities()))
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun remoteIdAssignedAfterNoteWasLoadedIsKept() {
        val note = addNewNote()
        db.noteDao.updateRemoteId(note.id, REMOTE_ID)

        db.noteDao.updateNoteKeepingRemoteId(note)

        assertEquals(REMOTE_ID, db.noteDao.getRemoteId(note.id))
        assertEquals(REMOTE_ID, note.remoteId)
    }

    @Test
    fun remoteIdAssignedRightBeforeTheWriteTransactionIsKept() {
        val note = addNewNote()
        onNextTransaction = { db.noteDao.updateRemoteId(note.id, REMOTE_ID) }

        db.noteDao.updateNoteKeepingRemoteId(note)

        assertEquals(REMOTE_ID, db.noteDao.getRemoteId(note.id))
    }

    /**
     * Room starts transactions of its own on other threads.
     */
    private fun runPendingAction(sql: String) {
        if (Thread.currentThread() !== testThread || !sql.startsWith("BEGIN")) return
        val action = onNextTransaction
        onNextTransaction = null
        action?.invoke()
    }

    private fun addNewNote(): Note {
        val note = Note(
            0, null, Calendar.getInstance(), "Title", "Text", "", false, null, DBStatus.LOCAL_EDITED, accountId, "", 0
        )
        return db.noteDao.getNoteById(db.noteDao.addNote(note))
    }

    companion object {
        private const val REMOTE_ID = 42L
    }
}
