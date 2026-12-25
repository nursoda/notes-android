/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package it.niedermann.owncloud.notes.persistence

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker.Result
import androidx.work.WorkerParameters
import com.nextcloud.android.sso.api.ParsedResponse
import com.nextcloud.android.sso.exceptions.NextcloudHttpRequestFailedException
import com.nextcloud.android.sso.model.SingleSignOnAccount
import io.reactivex.Observable
import it.niedermann.owncloud.notes.persistence.entity.Account
import it.niedermann.owncloud.notes.persistence.sync.OcsAPI
import it.niedermann.owncloud.notes.shared.model.Capabilities
import it.niedermann.owncloud.notes.shared.model.OcsResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.HttpURLConnection
import java.util.concurrent.ExecutorService

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CapabilitiesPerAccountTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: NotesDatabase
    private lateinit var repo: NotesRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, NotesDatabase::class.java).allowMainThreadQueries().build()
        repo = createRepository()
        replaceRepositoryInstance(repo)
        listOf(FIRST, SECOND).forEach { name ->
            db.accountDao.insert(Account(SERVER_URL, name, name, null, Capabilities()))
        }
        NotesTestingUtil.mockSingleSignOn(ssoAccount(FIRST), ssoAccount(SECOND))
    }

    @After
    fun tearDown() {
        ApiProvider.getInstance().invalidateAPICache()
        replaceRepositoryInstance(null)
        db.close()
    }

    @Test
    fun accountsKeepTheirOwnCapabilities() {
        respond(FIRST, passwordEnforced(true))
        respond(SECOND, passwordEnforced(false))

        assertEquals(Result.success(), runWorker())

        assertTrue(repo.getCapabilities(FIRST).publicPasswordEnforced)
        assertFalse(repo.getCapabilities(SECOND).publicPasswordEnforced)
    }

    @Test
    fun unchangedAccountDoesNotKeepOthersFromBeingRefreshed() {
        respond(FIRST, httpError(HttpURLConnection.HTTP_NOT_MODIFIED))
        respond(SECOND, passwordEnforced(true))

        assertEquals(Result.success(), runWorker())

        assertTrue(repo.getCapabilities(SECOND).publicPasswordEnforced)
    }

    @Test
    fun failingAccountDoesNotKeepOthersFromBeingRefreshed() {
        respond(FIRST, httpError(HttpURLConnection.HTTP_INTERNAL_ERROR))
        respond(SECOND, passwordEnforced(true))

        assertEquals(Result.failure(), runWorker())

        assertTrue(repo.getCapabilities(SECOND).publicPasswordEnforced)
    }

    @Test
    fun eTagIsOnlySentIfItBelongsToStoredCapabilities() {
        listOf(FIRST, SECOND).forEach { name ->
            repo.updateCapabilitiesETag(repo.getAccountByName(name).id, ETAG)
            respond(name, passwordEnforced(true))
        }
        repo.insertCapabilities(repo.getAccountByName(FIRST).id, Capabilities().apply { eTag = ETAG })

        runWorker()

        verify(ocsApi(FIRST)).getCapabilities(ETAG)
        verify(ocsApi(SECOND)).getCapabilities(null)
    }

    private fun ssoAccount(name: String) = SingleSignOnAccount(name, name, "1337", SERVER_URL, "")

    private fun runWorker(): Result = CapabilitiesWorker(context, mock(WorkerParameters::class.java)).doWork()

    private fun passwordEnforced(enforced: Boolean): Observable<ParsedResponse<OcsResponse<Capabilities>>> {
        val response = OcsResponse<Capabilities>().apply {
            ocs = OcsResponse.OcsWrapper<Capabilities>().apply {
                data = Capabilities().apply { publicPasswordEnforced = enforced }
            }
        }
        return Observable.just(ParsedResponse.of(response))
    }

    private fun httpError(status: Int): Observable<ParsedResponse<OcsResponse<Capabilities>>> =
        Observable.error(RuntimeException(NextcloudHttpRequestFailedException(context, status, IOException())))

    private fun respond(accountName: String, response: Observable<ParsedResponse<OcsResponse<Capabilities>>>) {
        val api = mock(OcsAPI::class.java)
        `when`(api.getCapabilities(any())).thenReturn(response)
        cacheOcsApi(accountName, api)
    }

    private fun ocsApi(accountName: String) = ApiProvider.getInstance().getOcsAPI(context, ssoAccount(accountName))

    private fun createRepository(): NotesRepository {
        val constructor = NotesRepository::class.java.declaredConstructors.single().apply { isAccessible = true }
        val executor = mock(ExecutorService::class.java)
        return constructor.newInstance(context, db, executor, executor, executor, ApiProvider.getInstance())
            as NotesRepository
    }

    private fun replaceRepositoryInstance(repository: NotesRepository?) {
        NotesRepository::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, repository)
    }

    @Suppress("UNCHECKED_CAST")
    private fun cacheOcsApi(accountName: String, api: OcsAPI) {
        val cache = ApiProvider::class.java.getDeclaredField("API_CACHE_OCS").apply { isAccessible = true }.get(null)
        (cache as MutableMap<String, OcsAPI>)[accountName] = api
    }

    companion object {
        private const val SERVER_URL = "https://example.org"
        private const val FIRST = "first@example.org"
        private const val SECOND = "second@example.org"
        private const val ETAG = "etag"
    }
}
