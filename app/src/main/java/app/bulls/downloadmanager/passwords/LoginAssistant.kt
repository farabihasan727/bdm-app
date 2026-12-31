package app.bulls.downloadmanager.passwords

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.bulls.downloadmanager.data.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** The script that watches sign-in forms, app/src/main/scripts/login.js. */
object LoginScript {
    const val FILE = "login.js"
    const val BRIDGE = "bdmLogin"

    class Message(val type: String, val username: String, val password: String, val title: String)

    /** A page can send anything, so everything has a limit. */
    fun parse(text: String?): Message? = try {
        val json = Json.parseToJsonElement(text.orEmpty()) as JsonObject
        fun field(name: String) = (json[name] as? JsonPrimitive)?.contentOrNull.orEmpty()
        Message(field("t"), field("u").trim(), field("p"), field("n").trim().take(120))
            .takeIf { it.username.length <= 200 && it.password.length <= 500 }
    } catch (_: Exception) {
        null
    }

    fun fill(username: String, password: String): String = buildJsonObject {
        put("t", "fill")
        put("u", username)
        put("p", password)
    }.toString()
}

/**
 * Listens to the sign-in forms of normal tabs, and holds what the screen offers: to save a password, or to fill one.
 * Incognito tabs are never connected to it. Main thread only, except for what PasswordRepository does.
 */
class LoginAssistant(private val passwords: PasswordRepository, settings: Flow<AppSettings>, private val scope: CoroutineScope, private val now: () -> Long) {
    /** What was typed. Only in memory, only until the question is answered. */
    private class Typed(val address: String, val site: String, val title: String, val username: String, val password: String, val at: Long) {
        /** The page that had the form is gone. What comes next shows whether the site accepted the password. */
        var hasLeft = false
    }

    class SaveOffer internal constructor(val tabId: Long, val site: String, val username: String, val isUpdate: Boolean, internal val save: suspend () -> PasswordRepository.Result)

    class FillOffer internal constructor(val tabId: Long, val site: String, val logins: List<SavedLogin>, internal val reply: (String) -> Unit)

    var saveOffer by mutableStateOf<SaveOffer?>(null)
        private set
    var fillOffer by mutableStateOf<FillOffer?>(null)
        private set

    private val typed = HashMap<Long, Typed>()
    private var config: AppSettings? = null
    private var lookup = 0

    init {
        scope.launch { settings.collect { config = it } }
    }

    /** Nothing is put into any page while both are switched off. */
    val isNeeded: Boolean get() = config.let { it == null || it.offerPasswords || it.fillPasswords }

    /** [origin] comes from the browser itself, not from the page, so a page cannot pretend to be another one. */
    fun onMessage(tabId: Long, origin: String, text: String?, reply: (String) -> Unit) {
        val site = LoginSite.of(origin) ?: return
        val message = LoginScript.parse(text) ?: return
        when (message.type) {
            "form" -> {
                // The next page asks for the password again: it was wrong.
                if (typed[tabId]?.hasLeft == true) typed.remove(tabId)
                offerToFill(tabId, site, reply)
            }
            "noform" -> endFill(tabId)
            "login" -> if (config?.offerPasswords == true && message.username.isNotEmpty() && message.password.isNotEmpty()) {
                typed[tabId] = Typed(origin, site, message.title, message.username, message.password, now())
            }
            "gone" -> offerToSave(tabId)
            "kept" -> typed.remove(tabId)
        }
    }

    fun onPageStarted(tabId: Long) {
        endFill(tabId)
        typed[tabId]?.hasLeft = true
    }

    fun onPageFinished(tabId: Long) {
        val last = typed[tabId]?.takeIf { it.hasLeft } ?: return
        scope.launch {
            // Enough for the new page to say that it has a form too.
            delay(SETTLE_MS)
            if (typed[tabId] === last) offerToSave(tabId)
        }
    }

    fun forget(tabId: Long) {
        typed.remove(tabId)
        if (saveOffer?.tabId == tabId) saveOffer = null
        endFill(tabId)
    }

    private fun endFill(tabId: Long) {
        // An answer from the database that is still on its way comes too late.
        lookup++
        if (fillOffer?.tabId == tabId) fillOffer = null
    }

    private fun offerToSave(tabId: Long) {
        val login = typed.remove(tabId) ?: return
        if (now() - login.at > LONGEST_MS) return
        scope.launch {
            val question = passwords.questionFor(login.site, login.username, login.password)
            if (question == PasswordRepository.Question.None) return@launch
            saveOffer = SaveOffer(tabId, login.site, login.username, question is PasswordRepository.Question.Update) {
                passwords.save(login.address, login.title, login.username, login.password)
            }
        }
    }

    private fun offerToFill(tabId: Long, site: String, reply: (String) -> Unit) {
        if (config?.fillPasswords != true) return
        val mine = ++lookup
        scope.launch {
            val found = passwords.of(site)
            if (found.isNotEmpty() && mine == lookup) fillOffer = FillOffer(tabId, site, found, reply)
        }
    }

    /** For the buttons on the screen. The answer goes back to the page on the main thread. */
    fun start(action: suspend () -> Unit) {
        scope.launch { action() }
    }

    /** Returns what to tell the user, or null when there is nothing to say. */
    suspend fun accept(offer: SaveOffer): String? {
        if (saveOffer === offer) saveOffer = null
        return if (offer.save() == PasswordRepository.Result.DONE) (if (offer.isUpdate) "Password updated" else "Password saved") else "The password could not be saved"
    }

    fun dismiss(offer: SaveOffer) {
        if (saveOffer === offer) saveOffer = null
    }

    suspend fun never(offer: SaveOffer) {
        dismiss(offer)
        passwords.never(offer.site)
    }

    fun dismiss(offer: FillOffer) {
        if (fillOffer === offer) fillOffer = null
    }

    /**
     * Sends the password to exactly the page that asked. If the tab shows another page by now, Android drops the message,
     * so it cannot reach a different site. Returns what to tell the user, or null.
     */
    suspend fun fill(offer: FillOffer, login: SavedLogin): String? {
        if (login.domain != offer.site) return null
        val password = passwords.passwordOf(login) ?: return "This password can no longer be read. Delete it and save it again."
        if (fillOffer !== offer) return null
        fillOffer = null
        offer.reply(LoginScript.fill(login.username, password))
        return null
    }

    private companion object {
        const val SETTLE_MS = 1_200L
        const val LONGEST_MS = 90_000L
    }
}
