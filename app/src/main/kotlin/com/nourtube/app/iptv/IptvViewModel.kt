package com.nourtube.app.iptv

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.NetworkFailureKind
import com.nourtube.app.core.common.NoVpnState
import com.nourtube.app.core.common.VpnState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import com.nourtube.app.core.ui.text.UiText
import com.nourtube.app.R

/**
 * App-scoped parental-unlock session (Round 7 review fix): "adult content revealed for this
 * session" must be one flag the WHOLE IPTV section shares — the unlock happens on the home top bar
 * but takes effect in the browse grids and master search, which run their own ViewModels. Resets on
 * process death by nature (in-memory), matching the pre-redesign per-session behavior.
 */
@Singleton
class IptvParentalSession @Inject constructor() {
    private val _adultUnlocked = MutableStateFlow(false)
    val adultUnlocked: StateFlow<Boolean> = _adultUnlocked.asStateFlow()

    fun setUnlocked(unlocked: Boolean) {
        _adultUnlocked.value = unlocked
    }
}

/**
 * Owns the IPTV login flow, the persisted [IptvCredentials], and the parental-lock PIN state
 * (Round 7: slimmed to exactly that — the old TabRow browser's category/channel/movie/series
 * loading machinery is gone; browsing now runs on [IptvCatalogRepository] + [IptvBrowseViewModel],
 * and the old init-time auto-load was double-fetching the live catalog on every login).
 */
@HiltViewModel
class IptvViewModel @Inject constructor(
    private val sourceFactory: IptvSourceFactory,
    private val credentialStore: IptvCredentialStore,
    private val parentalStore: IptvParentalStore = InMemoryIptvParentalStore(),
    private val parentalSession: IptvParentalSession = IptvParentalSession(),
    // Read-only, and only ever used to word a failure message. Nothing here routes around a VPN.
    private val vpnState: VpnState = NoVpnState,
) : ViewModel() {

    val credentials: StateFlow<IptvCredentials?> =
        credentialStore.credentials.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Whether this build ships with its own IPTV line (the `shared` flavour). When true the section
     * signs itself in and never shows the login form, the logout button, or the account footer —
     * the people the owner hands that build to shouldn't see a portal login at all, let alone be
     * able to sign the account out and be left with a dead app.
     */
    val isPreconfiguredAccount: Boolean = BundledIptvAccount.isPreconfigured

    init {
        // Sign in with the bundled line on first launch, once. Written straight to the store rather
        // than run through login(), because a network round-trip on startup would leave the section
        // showing an empty state until it landed — these credentials are known-good at build time.
        if (BundledIptvAccount.isPreconfigured) {
            viewModelScope.launch {
                if (credentialStore.credentials.first() == null) {
                    BundledIptvAccount.credentialsOrNull()?.let { credentialStore.save(it) }
                }
            }
        }
    }

    private val _isLoggingIn = MutableStateFlow(false)
    val isLoggingIn: StateFlow<Boolean> = _isLoggingIn.asStateFlow()

    /**
     * Why the last login attempt failed, as a [UiText] rather than a finished sentence.
     *
     * A `ViewModel` has no `Context` and so cannot see the language the user chose — building the
     * English sentence here is what left this screen in English on an Arabic phone. The screen
     * resolves it when it draws it, against the Activity's locale-wrapped resources.
     */
    private val _loginError = MutableStateFlow<UiText?>(null)
    val loginError: StateFlow<UiText?> = _loginError.asStateFlow()

    fun login(server: String, username: String, password: String) {
        if (_isLoggingIn.value) return
        val normalizedServer = normalizeIptvServerUrl(server)
        if (normalizedServer.isBlank() || username.isBlank() || password.isBlank()) {
            _loginError.value = UiText.res(R.string.iptv_login_missing_fields)
            return
        }
        val creds = IptvCredentials(normalizedServer, username.trim(), password)
        viewModelScope.launch {
            _isLoggingIn.value = true
            _loginError.value = null
            val workingCreds = attemptLoginWithHttpFallback(creds)
            if (workingCreds != null) {
                credentialStore.save(workingCreds)
                // Best-effort: the home footer's expiration/username. A failure here must never
                // fail an otherwise-successful login.
                runCatching { sourceFactory.create(workingCreds).accountInfo() }.getOrNull()
                    ?.let { credentialStore.saveAccountInfo(it) }
            } else {
                _loginError.value = loginFailureMessage()
            }
            _isLoggingIn.value = false
        }
    }

    /**
     * Tries [creds] as given; if that fails and the server URL is `https://`, retries once against
     * the `http://` equivalent before giving up. Many Xtream portals never terminate TLS at all, so a
     * user typing `https://` against an HTTP-only portal is a common trap, not a rare edge case
     * (confirmed on-device: a valid, active account failed login purely because of this). Returns the
     * credentials that actually worked -- possibly the http:// fallback, so it's what gets persisted
     * and the user never has to retype -- or null if both attempts failed.
     */
    private suspend fun attemptLoginWithHttpFallback(creds: IptvCredentials): IptvCredentials? {
        val source = sourceFactory.create(creds)
        if (runCatching { source.login() }.getOrDefault(false)) {
            lastLoginFailure = null
            return creds
        }
        lastLoginFailure = source.lastFailure()
        if (!creds.serverUrl.startsWith("https://")) return null
        val httpCreds = creds.copy(serverUrl = "http://" + creds.serverUrl.removePrefix("https://"))
        val httpSource = sourceFactory.create(httpCreds)
        if (runCatching { httpSource.login() }.getOrDefault(false)) {
            lastLoginFailure = null
            return httpCreds
        }
        // The http:// attempt is the one that decides, since it is the last thing tried -- but only
        // when it produced a reason of its own. A portal that refuses the address answers both
        // attempts the same way, and either reason is the right one to show.
        httpSource.lastFailure()?.let { lastLoginFailure = it }
        return null
    }

    /** Why the last login attempt failed at the network level, if the source could say. */
    private var lastLoginFailure: NetworkFailureKind? = null

    /**
     * What to tell the user after a failed login.
     *
     * The old text was always *"Login failed — check the server URL, username and password."* When
     * the owner ran a device-level VPN and the portal refused its datacenter exit address, that
     * sent them to re-check three things that were all correct. A network-level reason is reported
     * as what it is; only a genuine rejection by a reachable portal still blames the credentials.
     */
    private fun loginFailureMessage(): UiText = when (val kind = lastLoginFailure) {
        // The portal answered, and said no. Credentials really are the likely problem.
        null -> UiText.res(R.string.iptv_login_failed)
        else -> UiText.Failure(kind, vpnState.isActive(), R.string.iptv_portal_service_name)
    }

    fun logout() {
        viewModelScope.launch {
            credentialStore.clear()
            _loginError.value = null
            // Re-lock for the next session; the PIN itself is a device setting, not per-account, so
            // it stays configured across logout (matches how the PIN survives an app restart too).
            parentalSession.setUnlocked(false)
        }
    }

    // --- Parental lock (PIN + session unlock; consumed by home header + browse/search filters) ---

    /** The configured parental-lock PIN (device-wide), or null if parental lock isn't set up. */
    val parentalPin: StateFlow<String?> =
        parentalStore.pin.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** True once the correct PIN has been entered this session (app-scoped, see [IptvParentalSession]). */
    val isAdultContentUnlocked: StateFlow<Boolean> = parentalSession.adultUnlocked

    /** Set by a failed [unlockAdultContent] attempt, for the PIN dialog to surface; cleared on success. */
    /** The PIN error, as a [UiText] — see [loginError] for why it is not a finished string. */
    private val _parentalError = MutableStateFlow<UiText?>(null)
    val parentalError: StateFlow<UiText?> = _parentalError.asStateFlow()

    /** Configures (or replaces) the device's parental-lock PIN. */
    fun setParentalPin(pin: String) {
        viewModelScope.launch { parentalStore.setPin(pin) }
    }

    /** Turns parental lock back off entirely (no more PIN configured -> nothing gets hidden). */
    fun clearParentalPin() {
        viewModelScope.launch {
            parentalStore.clearPin()
            parentalSession.setUnlocked(false)
        }
    }

    /** Checks [pin] against the configured PIN; on success, reveals is_adult content for this session. */
    fun unlockAdultContent(pin: String) {
        viewModelScope.launch {
            if (parentalStore.pin.first() == pin) {
                parentalSession.setUnlocked(true)
                _parentalError.value = null
            } else {
                _parentalError.value = UiText.res(R.string.iptv_parental_wrong_pin)
            }
        }
    }

    /** Re-hides is_adult content for the rest of this session (until [unlockAdultContent] again). */
    fun lockAdultContent() {
        parentalSession.setUnlocked(false)
    }
}
