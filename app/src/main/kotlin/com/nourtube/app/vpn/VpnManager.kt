package com.nourtube.app.vpn

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject
import javax.inject.Singleton

/**
 * App-wide VPN state holder for the External Browser tab (B6). Owns the connection state and the
 * currently-selected server, and drives the pluggable [OpenVpnEngine]. Kept honest: when no real
 * engine is installed, [connect] fails with the engine's reason instead of reporting a fake
 * "connected" — the UI shows that reason.
 *
 * A real ics-openvpn-backed [OpenVpnEngine] would additionally push live progress (connecting →
 * connected → disconnected/error) back into [state] via callbacks; this manager already exposes the
 * flows that such an engine would update.
 */
@Singleton
class VpnManager @Inject constructor(
    private val engine: OpenVpnEngine,
) {
    // App-lifetime scope for mirroring the engine's live state into [state].
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(VpnConnectionState.Disconnected)
    val state: StateFlow<VpnConnectionState> = _state.asStateFlow()

    private val _selectedServer = MutableStateFlow<VpnServerConfig?>(null)
    val selectedServer: StateFlow<VpnServerConfig?> = _selectedServer.asStateFlow()

    /** A user-facing status/error line (e.g. why the tunnel isn't active), or `null`. */
    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    /** Whether a real OpenVPN engine is present (so connecting can actually establish a tunnel). */
    val isEngineAvailable: Boolean get() = engine.unavailableReason == null

    /** The engine's own connection log, for the VPN sheet's diagnostics section. */
    val connectionLog: StateFlow<List<String>> get() = engine.connectionLog

    init {
        // A real engine drives the connection state via callbacks; mirror it here. (The no-op engine
        // never leaves Disconnected, and its connect() failure is set directly in connect() below.)
        // Declared after the state fields above so they're initialized before this runs.
        if (isEngineAvailable) {
            engine.connectionState.onEach { _state.value = it }.launchIn(scope)
            // Surface the engine's live status detail (OpenVPN state / error) so a stuck or failed
            // connection shows why instead of silently doing nothing.
            engine.statusDetail.onEach { _statusMessage.value = it }.launchIn(scope)
        }
    }

    /**
     * Attempt to connect through [server]. With a real engine this moves to [VpnConnectionState
     * .Connecting] and hands the config to the engine (which then drives the state to Connected or
     * Failed). Without one, it moves to [VpnConnectionState.Failed] and surfaces the engine's
     * unavailable reason — never a false "connected".
     */
    fun connect(server: VpnServerConfig) {
        _selectedServer.value = server
        val unavailableReason = engine.unavailableReason
        if (unavailableReason != null) {
            _state.value = VpnConnectionState.Failed
            _statusMessage.value = unavailableReason
            return
        }
        _statusMessage.value = null
        _state.value = VpnConnectionState.Connecting
        engine.connect(server)
    }

    fun disconnect() {
        engine.disconnect()
        _state.value = VpnConnectionState.Disconnected
        _selectedServer.value = null
        _statusMessage.value = null
    }
}
