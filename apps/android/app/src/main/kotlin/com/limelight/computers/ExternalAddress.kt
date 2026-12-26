package com.limelight.computers

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.utils.NetHelper
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.locks.Lock
import java.util.concurrent.locks.ReentrantLock

// The WAN address of the device, asked from a STUN server, which a host on the same network most
// likely has too.
internal class ExternalAddress(private val service: Context) {
    private val defaultNetworkLock: Lock = ReentrantLock()

    // If the active address is a site-local address (RFC 1918),
    // then use STUN to populate the external address field if
    // it's not set already.
    fun populateExternalAddressOfSiteLocalHost(details: ComputerDetails) {
        try {
            if (details.remoteAddress == null) {
                // The Java dereferenced the active address here, so a host without one
                // threw a NullPointerException.
                val addr = InetAddress.getByName(checkNotNull(details.activeAddress).address)
                if (addr.isSiteLocalAddress) {
                    populateExternalAddress(details)
                }
            }
        } catch (ignored: UnknownHostException) {}
    }

    // The Java called getAllNetworks, which is deprecated since Android 12 and is still the call
    // that finds the network under a VPN. It unlocked the network state without a finally, so a
    // call that threw kept the lock for good, and the process bound to its network.
    // Kept (BORE-178): getAllNetworks finds the network under a VPN; the replacement
    // (registerDefaultNetworkCallback) reports a different set of networks and needs a device check
    // under a VPN first (Sprint 19 or later). The nesting of the loop goes with that change.
    @Suppress("DEPRECATION", "NestedBlockDepth")
    fun populateExternalAddress(details: ComputerDetails) {
        val activeNetworkIsVpn = NetHelper.isActiveNetworkVpn(service)
        val connMgr = service.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

        // Check if we're currently connected to a VPN which may send our
        // STUN request from an unexpected interface
        if (activeNetworkIsVpn) {
            // Acquire the default network lock since we could be changing global process state
            defaultNetworkLock.lock()
            try {
                var boundToNetwork = false
                try {
                    // On Lollipop or later, we can bind our process to the underlying interface
                    // to ensure our STUN request goes out on that interface or not at all (which
                    // is preferable to getting a VPN endpoint address back).
                    val networks = connMgr.allNetworks
                    for (net in networks) {
                        val netCaps = connMgr.getNetworkCapabilities(net)
                        if (netCaps != null) {
                            if (
                                !netCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                                    !netCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                            ) {
                                // This network looks like an underlying multicast-capable
                                // transport, so let's guess that it's probably where our mDNS
                                // response came from.
                                if (connMgr.bindProcessToNetwork(net)) {
                                    boundToNetwork = true
                                    break
                                }
                            }
                        }
                    }

                    // Perform the STUN request if we bound to a network
                    if (boundToNetwork) {
                        val stunResolvedAddress =
                            NvConnection.findExternalAddressForMdns(STUN_SERVER, STUN_PORT)
                        if (stunResolvedAddress != null) {
                            // We don't know for sure what the external port is, so we will have to
                            // guess. When we contact the PC (if we haven't already), it will update
                            // the port.
                            details.remoteAddress =
                                ComputerDetails.AddressTuple(
                                    stunResolvedAddress,
                                    details.guessExternalPort(),
                                )
                        }
                    }
                } finally {
                    // Unbind from the network
                    if (boundToNetwork) {
                        connMgr.bindProcessToNetwork(null)
                    }
                }
            } finally {
                // Unlock the network state
                defaultNetworkLock.unlock()
            }
        }
    }

    private companion object {
        private const val STUN_SERVER = "stun.moonlight-stream.org"
        private const val STUN_PORT = 3478
    }
}
