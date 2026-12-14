package com.meteocool.stormlog

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import com.meteocool.R
import com.meteocool.app.app
import com.meteocool.environment.MeteocoolEnvironment
import com.meteocool.network.ApiClient
import com.meteocool.notifications.Registration
import com.meteocool.ui.MeteocoolActivity
import com.meteocool.ui.theme.setScreen
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.util.Locale

/** What the storm log shows. */
sealed interface StormLogPage {
    data object Loading : StormLogPage

    /** What the log keeps, before anything is kept. */
    data object Consent : StormLogPage

    /** Something that stopped it, and whether the log could be turned off instead. */
    class Message(@param:StringRes val text: Int, val canTurnOff: Boolean, val retry: () -> Unit) : StormLogPage

    data object Passages : StormLogPage
}

/** An in-memory native log. Opening it never starts logging without explicit consent and a successful wipe. */
class StormLogActivity : ComponentActivity() {
    private var page by mutableStateOf<StormLogPage>(StormLogPage.Loading)
    private var started = false
    private val consent by lazy { StormLogConsent(app.prefs.sp) }
    private val api = ApiClient()
    private var job: Job? = null
    private var entries by mutableStateOf(emptyList<StormPassage>())
    private var detail by mutableStateOf<StormPassage?>(null)
    private var order by mutableStateOf(StormSort.RECENT)
    private var session: Session? = null

    private data class Session(val apiBase: String, val token: String, val mapHost: String) {
        val key: String get() = StormLogRules.context(apiBase, token)
    }

    private fun currentSession(): Session? {
        if (MeteocoolEnvironment.current != MeteocoolEnvironment.STAGING) return null
        val token = app.prefs.pushToken?.takeIf { Registration.isValidToken(it) } ?: return null
        return Session(MeteocoolEnvironment.currentApiBase, token, MeteocoolEnvironment.current.webHost)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (MeteocoolEnvironment.current != MeteocoolEnvironment.STAGING) { finish(); return }
        order = StormSort.entries.firstOrNull {
            it.name.lowercase(Locale.ROOT) == app.prefs.sp.getString(StormLogConsent.SORT, "recent")
        } ?: StormSort.RECENT
        setScreen {
            StormLogScreen(
                page, entries, order, detail,
                onLeave = ::finish,
                onTurnOn = ::turnOn,
                onRefresh = { ready()?.let(::load) },
                onWipe = ::wipeAfterAsking,
                onSort = { picked ->
                    order = picked
                    app.prefs.sp.edit { putString(StormLogConsent.SORT, picked.name.lowercase(Locale.ROOT)) }
                },
                onOpen = { passage -> detail = passage.takeIf { ready() != null } },
                onClose = { detail = null },
                mapUrl = { passage -> session?.let { StormLogRules.shareUrl(passage.shareUrl, it.mapHost) } },
                onMap = ::showOnMap,
                onShare = ::share,
            )
        }
        lifecycleScope.launch {
            MeteocoolEnvironment.changes.drop(1).collect { if (it != MeteocoolEnvironment.STAGING) finish() }
        }
        start()
        started = true
    }

    override fun onResume() {
        super.onResume()
        if (started && currentSession() != session) start()
    }

    private fun start() {
        job?.cancel()
        entries = emptyList()
        detail = null
        session = currentSession()
        val current = session
        when {
            current == null -> message(R.string.storm_log_unregistered) { start() }
            consent.pending(current.key) -> message(R.string.storm_log_wipe_pending) { wipe(current) }
            consent.enabled(current.key) -> load(current)
            else -> page = StormLogPage.Consent
        }
    }

    private fun current(expected: Session) = !isFinishing && expected == currentSession() && expected == session

    /** The session the log on screen belongs to, or null, and then it starts over. */
    private fun ready(): Session? = session?.takeIf { current(it) && consent.enabled(it.key) } ?: run { start(); null }

    private fun message(@StringRes text: Int, retry: () -> Unit) {
        page = StormLogPage.Message(text, session?.let { consent.enabled(it.key) || consent.enabling(it.key) } == true, retry)
    }

    private fun turnOn() {
        val current = session ?: return
        if (!current(current)) return
        consent.begin(current.key, enableAfterWipe = true)
        wipe(current)
    }

    /** Deletes the log, and turns it off with [disable]; the screen has asked first. */
    private fun wipeAfterAsking(disable: Boolean) {
        val current = session ?: return
        if (!current(current)) return
        consent.begin(current.key, enableAfterWipe = !disable)
        wipe(current)
    }

    private fun load(current: Session) {
        job?.cancel()
        page = StormLogPage.Loading
        job = lifecycleScope.launch {
            val response = api.request(current.apiBase, "${StormLogRules.PATH}?limit=${StormLogRules.LIMIT}",
                headers = mapOf(StormLogRules.TOKEN_HEADER to current.token))
            if (!current(current) || !consent.enabled(current.key)) return@launch
            val loaded = response?.takeIf { it.status in 200..299 }?.let { StormLogRules.decode(it.body) }
            if (loaded == null) { entries = emptyList(); message(R.string.storm_log_failed) { load(current) } }
            else { entries = loaded; page = StormLogPage.Passages }
        }
    }

    private fun wipe(current: Session) {
        if (!current(current) || !consent.pending(current.key)) return
        job?.cancel()
        entries = emptyList()
        detail = null
        page = StormLogPage.Loading
        job = lifecycleScope.launch {
            // Stop collection before deleting; the registration mutex drains any earlier enabled POST.
            if (app.registration.canRegister()) app.registration.refreshRegistration().join()
            else app.registration.refreshAuthorization().join()
            if (!current(current)) return@launch
            if (app.registration.syncFailed.value || (!app.registration.canRegister() && app.prefs.registrationOrigin != null)) {
                message(R.string.storm_log_wipe_pending) { wipe(current) }
                return@launch
            }
            val response = api.request(current.apiBase, StormLogRules.PATH, "DELETE",
                mapOf(StormLogRules.TOKEN_HEADER to current.token))
            if (!current(current)) return@launch
            if (response != null && StormLogRules.deleted(response.status, response.body)) {
                // The API logs nothing until a registration says it is on, which the one above did not.
                if (consent.complete(current.key)) app.registration.refreshRegistration()
                page = if (consent.enabled(current.key)) StormLogPage.Passages else StormLogPage.Consent
            } else message(R.string.storm_log_wipe_pending) { wipe(current) }
        }
    }

    private fun showOnMap(url: String) {
        if (session?.let(::current) != true) return
        startActivity(Intent(this, MeteocoolActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse(url)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        })
    }

    private fun share(url: String) {
        if (session?.let(::current) != true) return
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, url)
        }, getString(R.string.map_share)))
    }
}
