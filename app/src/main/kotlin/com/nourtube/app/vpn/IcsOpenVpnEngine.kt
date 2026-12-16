package com.nourtube.app.vpn

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import dagger.hilt.android.qualifiers.ApplicationContext
import de.blinkt.openvpn.core.ConfigParser
import de.blinkt.openvpn.core.ConnectionStatus
import de.blinkt.openvpn.core.IOpenVPNServiceInternal
import de.blinkt.openvpn.core.OpenVPNService
import de.blinkt.openvpn.core.ProfileManager
import de.blinkt.openvpn.core.VPNLaunchHelper
import de.blinkt.openvpn.core.VpnStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.StringReader
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The real OpenVPN engine (B6), backed by the bundled ics-openvpn library (`de.blinkt.openvpn`).
 *
 * - **connect**: parses the server's `.ovpn` config into a [de.blinkt.openvpn.VpnProfile], registers
 *   it in [ProfileManager], then starts the tunnel via [VPNLaunchHelper.startOpenVpn] (the same call
 *   `openvpn_flutter` — and therefore the working reference app — uses). The system VpnService-consent
 *   dialog is handled by the caller *before* connect (see the browser VPN UI), since startOpenVpn
 *   assumes consent is already granted; this avoids depending on ics-openvpn's LaunchVPN activity and
 *   its merged resources.
 * - **disconnect**: binds `OpenVPNService` and calls `stopVPN` over its AIDL interface.
 * - **state**: registers as a [VpnStatus.StateListener] and maps ics-openvpn's [ConnectionStatus]
 *   levels into [VpnConnectionState], exposed via [connectionState] (which [VpnManager] mirrors).
 *
 * NOTE: ics-openvpn's app-level init (notification channels + status listener) is done in
 * `NourTubeApplication`, since the library's own Application class isn't used. Runtime behavior
 * (the consent flow, the foreground service on Android 14) still needs device verification — this
 * wires the engine and compiles against the real API, but no tunnel was established here.
 */
@Singleton
class IcsOpenVpnEngine @Inject constructor(
    @ApplicationContext private val context: Context,
) : OpenVpnEngine, VpnStatus.StateListener {

    // A real engine is present -> the UI shows live status instead of an "unavailable" note.
    override val unavailableReason: String? = null

    private val _connectionState = MutableStateFlow(VpnConnectionState.Disconnected)
    override val connectionState: StateFlow<VpnConnectionState> = _connectionState.asStateFlow()

    private val _statusDetail = MutableStateFlow<String?>(null)
    override val statusDetail: StateFlow<String?> = _statusDetail.asStateFlow()

    private val _connectionLog = MutableStateFlow<List<String>>(emptyList())

    /**
     * The tail of OpenVPN's own log, newest last — what the VPN sheet shows when a connection is
     * being attempted or has failed.
     *
     * 0.20.4: the tunnel doesn't come up on the owner's phone and the state listener alone can't say
     * why — it only reports *that* the level changed. The actual reason ("TLS handshake failed",
     * "Cannot resolve host", "AUTH_FAILED", a carrier blocking the port) is in these lines and
     * nowhere else. The app is sideloaded with no adb, so surfacing them in-app is the only way to
     * see them; that's exactly how the 0.20.1 crash got solved in one round instead of by guesswork.
     */
    override val connectionLog: StateFlow<List<String>> = _connectionLog.asStateFlow()

    init {
        VpnStatus.addStateListener(this)
        // Log lines arrive on the library's own thread; StateFlow.value is thread-safe. Wrapped
        // because the log API is the part of ics-openvpn most likely to differ across forks, and a
        // missing log must never stop the VPN from working.
        runCatching {
            VpnStatus.addLogListener { logItem ->
                val line = runCatching { logItem.getString(context) }.getOrNull()
                    ?: logItem.toString()
                if (line.isNotBlank()) {
                    _connectionLog.value = (_connectionLog.value + line).takeLast(MAX_LOG_LINES)
                }
            }
        }
    }

    /** Drop the log so a fresh attempt isn't read against the previous one's errors. */
    fun clearLog() {
        _connectionLog.value = emptyList()
    }

    override fun connect(config: VpnServerConfig) {
        clearLog()
        try {
            val parser = ConfigParser()
            // Remove directives the bundled 2.5_master binary treats as a fatal config error — see
            // sanitizeOvpnConfig. Without this every VPN Gate config died at parse time.
            parser.parseConfig(StringReader(sanitizeOvpnConfig(config.ovpnConfig)))
            val profile = parser.convertProfile()
            profile.mName = config.serverName

            val profileManager = ProfileManager.getInstance(context)
            profileManager.addProfile(profile)
            profileManager.saveProfileList(context)
            // **This line is why tapping a server used to close the app.** `addProfile` only puts the
            // profile in the in-memory map and `saveProfileList` only writes the *index*; neither
            // writes the profile's own `<uuid>.vp` file. `OpenVPNService` runs in this same process
            // and looks the profile up from disk by UUID on start — with no file it got null and
            // died on it, taking the whole app down with it. `saveProfile` writes the file.
            profileManager.saveProfile(context, profile)

            _connectionState.value = VpnConnectionState.Connecting
            _statusDetail.value = "Starting ${config.serverName}…"
            // Consent is obtained by the UI before this is called (openvpn_flutter's flow).
            VPNLaunchHelper.startOpenVpn(profile, context)
        } catch (t: Throwable) {
            // Catches Throwable, not Exception: a bad .ovpn throws ConfigParseError, but a missing
            // native library or a stripped class throws an Error, and letting either escape here
            // kills the app instead of failing one connection attempt.
            _connectionState.value = VpnConnectionState.Failed
            _statusDetail.value = "Couldn't start ${config.serverName}: " +
                (t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName) +
                ". Try another server."
        }
    }

    override fun disconnect() {
        ProfileManager.setConntectedVpnProfileDisconnected(context)
        val intent = Intent(context, OpenVPNService::class.java).setAction(OpenVPNService.START_SERVICE)
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val vpnService = IOpenVPNServiceInternal.Stub.asInterface(service)
                runCatching { vpnService?.stopVPN(false) }
                runCatching { context.unbindService(this) }
            }

            override fun onServiceDisconnected(name: ComponentName?) {}
        }
        runCatching { context.bindService(intent, connection, Context.BIND_AUTO_CREATE) }
        _connectionState.value = VpnConnectionState.Disconnected
    }

    // ---- VpnStatus.StateListener ----

    override fun updateState(
        state: String?,
        logmessage: String?,
        localizedResId: Int,
        level: ConnectionStatus?,
        intent: Intent?,
    ) {
        _connectionState.value = when (level) {
            ConnectionStatus.LEVEL_CONNECTED -> VpnConnectionState.Connected
            ConnectionStatus.LEVEL_NOTCONNECTED -> VpnConnectionState.Disconnected
            ConnectionStatus.LEVEL_AUTH_FAILED -> VpnConnectionState.Failed
            else -> VpnConnectionState.Connecting
        }
        // Only surface status detail while actually connecting or on a real failure. The idle
        // states ("NOPROCESS"/"DISCONNECTED") are internal OpenVPN noise that read as scary errors
        // to a user who simply hasn't connected yet (Round 10) -- suppress them.
        val rawState = state?.trim().orEmpty()
        val isIdleNoise = level == ConnectionStatus.LEVEL_NOTCONNECTED ||
            rawState.equals("NOPROCESS", ignoreCase = true) ||
            rawState.equals("DISCONNECTED", ignoreCase = true)
        _statusDetail.value = if (isIdleNoise) {
            null
        } else {
            buildString {
                rawState.takeIf { it.isNotBlank() }?.let { append(it) }
                logmessage?.takeIf { it.isNotBlank() && it != state }?.let {
                    if (isNotEmpty()) append(": ")
                    append(it)
                }
            }.ifBlank { null }
        }
    }

    override fun setConnectedVPN(uuid: String?) = Unit

    private companion object {
        /** Enough to carry a full handshake attempt without growing without bound. */
        const val MAX_LOG_LINES = 80
    }
}
