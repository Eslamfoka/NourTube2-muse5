package com.nourtube.app.vpn

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Binds the VPN engine (B6) to the real ics-openvpn-backed [IcsOpenVpnEngine]. Swap this to
 * [UnavailableOpenVpnEngine] to fall back to the honest no-op (e.g. if the native engine is removed);
 * every other piece ([VpnManager], the browser UI, the server fetch) works against the interface.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class VpnModule {

    @Binds
    abstract fun bindOpenVpnEngine(engine: IcsOpenVpnEngine): OpenVpnEngine
}
