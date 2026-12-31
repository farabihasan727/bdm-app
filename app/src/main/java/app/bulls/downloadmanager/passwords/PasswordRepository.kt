package app.bulls.downloadmanager.passwords

import java.security.GeneralSecurityException
import java.security.ProviderException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** All saved sign-ins. Encryption and the database never run on the thread that draws the screen. */
class PasswordRepository(private val dao: PasswordDao, private val cipher: PasswordCipher, private val now: () -> Long = System::currentTimeMillis) {
    private val lock = Mutex()

    val logins: Flow<List<SavedLogin>> = dao.observe()
    val neverSaved: Flow<List<NeverSaved>> = dao.observeNever()

    /** What to ask after a sign-in. */
    sealed interface Question {
        data object None : Question
        data object Save : Question
        class Update(val login: SavedLogin) : Question
    }

    enum class Result { DONE, ALREADY_THERE, NOT_ENCRYPTED }

    suspend fun of(domain: String): List<SavedLogin> = withContext(Dispatchers.IO) { dao.of(domain) }

    /** Null when it cannot be read any more. */
    suspend fun passwordOf(login: SavedLogin): String? = withContext(Dispatchers.IO) { cipher.open(login) }

    suspend fun questionFor(domain: String, username: String, password: String): Question = withContext(Dispatchers.IO) {
        if (dao.isNever(domain) > 0) return@withContext Question.None
        val known = same(domain, username) ?: return@withContext Question.Save
        if (cipher.open(known) == password) Question.None else Question.Update(known)
    }

    /** Saves a new sign-in, or puts the new password into the one that is already there for this name. */
    suspend fun save(address: String, title: String, username: String, password: String): Result = change {
        val domain = LoginSite.of(address) ?: return@change Result.NOT_ENCRYPTED
        val sealed = cipher.seal(password, domain)
        val known = same(domain, username)
        if (known != null) {
            dao.update(known.copy(encryptedPassword = sealed.text, iv = sealed.iv, updatedAt = now()))
        } else {
            val time = now()
            dao.insert(SavedLogin(0, domain, LoginSite.originOf(address), title.trim().take(120), username, sealed.text, sealed.iv, time, time))
        }
        // Someone who saves a password here has changed their mind about "Never".
        dao.removeNever(domain)
        Result.DONE
    }

    /** Changes made by hand. Two entries with the same site and name are not possible. */
    suspend fun edit(login: SavedLogin, address: String, username: String, password: String): Result = change {
        val domain = LoginSite.of(address) ?: return@change Result.NOT_ENCRYPTED
        val other = same(domain, username)
        if (other != null && other.id != login.id) return@change Result.ALREADY_THERE
        val sealed = cipher.seal(password, domain)
        dao.update(
            login.copy(
                domain = domain, originUrl = LoginSite.originOf(address), username = username,
                encryptedPassword = sealed.text, iv = sealed.iv, updatedAt = now(),
            ),
        )
        Result.DONE
    }

    /** For "+": does not silently replace a password that is already there. */
    suspend fun add(address: String, username: String, password: String): Result {
        val domain = LoginSite.of(address) ?: return Result.NOT_ENCRYPTED
        if (withContext(Dispatchers.IO) { same(domain, username) } != null) return Result.ALREADY_THERE
        return save(address, "", username, password)
    }

    suspend fun delete(login: SavedLogin) = withContext(Dispatchers.IO) { dao.delete(login.id) }
    suspend fun never(domain: String) = withContext(Dispatchers.IO) { dao.addNever(NeverSaved(domain, now())) }
    suspend fun askAgain(domain: String) = withContext(Dispatchers.IO) { dao.removeNever(domain) }

    /** Capital letters make no difference in names and e-mail addresses. */
    private suspend fun same(domain: String, username: String) = dao.of(domain).firstOrNull { it.username.equals(username, ignoreCase = true) }

    private suspend fun change(action: suspend () -> Result): Result = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                action()
            } catch (_: GeneralSecurityException) {
                Result.NOT_ENCRYPTED // Without encryption nothing is saved.
            } catch (_: ProviderException) {
                Result.NOT_ENCRYPTED // The phone's key storage does not answer.
            }
        }
    }
}
