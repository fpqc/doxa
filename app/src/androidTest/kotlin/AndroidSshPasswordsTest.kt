package io.github.fpqc.doxa

import androidx.credentials.GetPasswordOption
import androidx.credentials.PasswordCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AndroidSshPasswordsTest {
    private val pin = "SHA256:" + "A".repeat(43)
    private val account = SftpDestination("books.lan", 2222, "reader", "/private/books", pin)
    private val id = "Doxa SSH reader@books.lan:2222 $pin"
    private val secret = " example password "

    @Test fun fillAndSaveUseTheExactPinnedAccountAcrossFoldersWithoutAutoSelection() = runBlocking {
        AndroidSshPasswords.save(account, secret) { request ->
            assertEquals(id, request.id)
            assertEquals(secret, request.password)
            assertFalse(request.isAutoSelectAllowed)
        }
        val filled = AndroidSshPasswords.fill(account.copy(folder = "/another")) { request ->
            val option = request.credentialOptions.single() as GetPasswordOption
            assertEquals(setOf(id), option.allowedUserIds)
            assertFalse(option.isAutoSelectAllowed)
            PasswordCredential(id, secret)
        }
        assertEquals(secret, filled)
        AndroidSshPasswords.save(account.copy(host = "::1"), secret) {
            assertEquals("Doxa SSH reader@[::1]:2222 $pin", it.id)
        }
    }

    @Test fun mismatchedProviderResultsNeverReplaceTheTypedPassword() {
        val changes = listOf(account.copy(host = "other.lan"), account.copy(port = 22),
            account.copy(user = "Reader"), account.copy(fingerprint = "SHA256:" + "B".repeat(42) + "A"))
        for (other in changes) {
            var field = "typed"
            val failure = assertThrows(SetupFailure::class.java) {
                runBlocking {
                    field = AndroidSshPasswords.fill(other) { request ->
                        val option = request.credentialOptions.single() as GetPasswordOption
                        assertFalse(id in option.allowedUserIds)
                        PasswordCredential(id, secret)
                    }
                }
            }
            assertEquals("typed", field)
            assertTrue(failure.reason.contains("doesn’t match"))
        }
    }

    @Test fun invalidAccountsAndMissingPasswordsNeverOpenAProvider() {
        for (bad in listOf(account.copy(fingerprint = null), account.copy(fingerprint = "SHA256:short"),
                account.copy(user = "bad\nname"), account.copy(host = "book\u202es.lan"),
                account.copy(host = "reader@books.lan"), account.copy(port = 0))) {
            assertThrows(SetupFailure::class.java) {
                runBlocking { AndroidSshPasswords.fill(bad) { throw AssertionError() } }
            }
            assertThrows(SetupFailure::class.java) {
                runBlocking { AndroidSshPasswords.save(bad, secret) { fail() } }
            }
        }
        assertThrows(SetupFailure::class.java) {
            runBlocking { AndroidSshPasswords.save(account, "") { fail() } }
        }
    }

    @Test fun cancellationsAndProviderErrorsPreserveEntriesAndOmitProviderDetails() {
        for (error in listOf(GetCredentialCancellationException(), NoCredentialException(), Exception(secret))) {
            var field = "typed"
            val failure = assertThrows(SetupFailure::class.java) {
                runBlocking { field = AndroidSshPasswords.fill(account) { throw error } }
            }
            assertEquals("typed", field)
            assertFalse(failure.reason.contains(secret))
        }
        for (error in listOf(CreateCredentialCancellationException(), Exception(secret))) {
            val failure = assertThrows(SetupFailure::class.java) {
                runBlocking { AndroidSshPasswords.save(account, secret) { throw error } }
            }
            assertTrue(failure.reason.startsWith("Signed in"))
            assertFalse(failure.reason.contains(secret))
        }
        assertThrows(CancellationException::class.java) {
            runBlocking { AndroidSshPasswords.fill(account) { throw CancellationException() } }
        }
        assertThrows(CancellationException::class.java) {
            runBlocking { AndroidSshPasswords.save(account, secret) { throw CancellationException() } }
        }
    }
}
