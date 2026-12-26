/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package it.niedermann.owncloud.notes.persistence

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import it.niedermann.owncloud.notes.persistence.entity.Account
import it.niedermann.owncloud.notes.persistence.entity.Note
import it.niedermann.owncloud.notes.shared.model.Capabilities
import it.niedermann.owncloud.notes.shared.model.DBStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NoteReadonlyTest {

    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var db: NotesDatabase
    private var accountId = 0L

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), NotesDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        accountId = db.accountDao.insert(Account("https://example.com", "user", ACCOUNT_NAME, null, Capabilities()))
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun rewritingTheRowKeepsReadonly() {
        val note = addNote(readonly = true)

        db.noteDao.updateNote(createNote(note.id, DBStatus.LOCAL_EDITED, note.readonly))

        assertReadonly(true, note)
    }

    @Test
    fun pullStoresReadonlyEvenIfNothingElseChanged() {
        for (readonly in listOf(true, false)) {
            val note = addNote(readonly = !readonly)

            assertEquals(1, pull(note, readonly))

            assertReadonly(readonly, note)
        }
    }

    @Test
    fun pushStoresReadonlyFromServerResponse() {
        val note = addNote(readonly = true, status = DBStatus.LOCAL_EDITED)

        db.noteDao.updateIfNotModifiedLocallyDuringSync(
            note.id, note.modified!!.timeInMillis, note.title, note.favorite, false, note.eTag, note.content,
            note.excerpt, note.content, note.category, note.favorite
        )

        assertReadonly(false, note)
    }

    private fun pull(note: Note, readonly: Boolean) =
        db.noteDao.updateIfNotModifiedLocallyAndAnyRemoteColumnHasChanged(
            note.id, note.modified!!.timeInMillis, note.title, note.favorite, readonly, note.category, note.eTag,
            note.content, note.excerpt
        )

    private fun assertReadonly(expected: Boolean, note: Note) =
        assertEquals(expected, db.noteDao.getNoteById(note.id).readonly)

    private fun addNote(readonly: Boolean, status: DBStatus = DBStatus.VOID): Note =
        db.noteDao.getNoteById(db.noteDao.addNote(createNote(0, status, readonly)))

    private fun createNote(id: Long, status: DBStatus, readonly: Boolean) = Note(
        id, null, Calendar.getInstance(), "Title", "Content", "", false, "1", status, accountId, "", 0, false, readonly
    )

    private companion object {
        const val ACCOUNT_NAME = "user@example.com"
    }
}
