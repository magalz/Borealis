package com.limelight.nvstream

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.net.RouteInfo
import android.os.Build
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogTag
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

internal class ServerConnectionType(
    private val appContext: Context,
    private val context: ConnectionContext,
) {
    @Throws(IOException::class)
    fun resolveServerAddress(): InetAddress {
        val serverAddress = checkNotNull(context.serverAddress)
        // Try to find an address that works for this host
        val addrs = InetAddress.getAllByName(serverAddress.address)
        if (addrs.isEmpty()) {
            throw IOException("No addresses found for $serverAddress")
        }
        return firstAnsweringAddress(addrs, serverAddress.port)
    }

    /** The first of [addrs] that accepts a connection on [port], or else the first one. */
    internal fun firstAnsweringAddress(addrs: Array<InetAddress>, port: Int): InetAddress {
        var failure: IOException? = null
        for (addr in addrs) {
            // Another address replaces the one that failed before.
            failure?.let {
                BorealisLog.d(
                    LogTag.LAUNCH,
                    "could not reach this address, trying the next",
                    "error" to it.javaClass.simpleName,
                )
            }
            try {
                Socket().use { s ->
                    s.setSoLinger(true, 0)
                    s.connect(InetSocketAddress(addr, port), CONNECT_TIMEOUT_MS)
                    return addr
                }
            } catch (e: IOException) {
                failure = e
            }
        }

        // If we made it here, we didn't manage to find a working address. We'll use the first
        // available address and hope for the best.
        BorealisLog.w(
            LogTag.LAUNCH,
            "no address of the host answered, using the first",
            "error" to checkNotNull(failure).javaClass.simpleName,
        )
        return addrs[0]
    }

    fun detectServerConnectionType(): Int {
        val connMgr =
            appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = connMgr.activeNetwork ?: return StreamConfiguration.STREAM_CFG_AUTO
        // If we can't determine the connection type, let moonlight-common-c decide.
        return remoteByTransport(connMgr.getNetworkCapabilities(activeNetwork))
            ?: typeByLink(connMgr.getLinkProperties(activeNetwork))
            ?: StreamConfiguration.STREAM_CFG_AUTO
    }

    /** The remote type for a VPN or a cellular network; null when [netCaps] do not say. */
    private fun remoteByTransport(netCaps: NetworkCapabilities?): Int? {
        if (netCaps == null) {
            return null
        }
        // VPNs are treated as remote connections. Cellular is always treated as remote to avoid any
        // possible issues with 464XLAT or similar technologies.
        val remote =
            netCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                !netCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) ||
                netCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        return if (remote) StreamConfiguration.STREAM_CFG_REMOTE else null
    }

    /**
     * Whether the server address is on-link, from the link properties of the network; null when
     * they do not say.
     */
    private fun typeByLink(linkProperties: LinkProperties?): Int? {
        if (linkProperties == null) {
            return null
        }
        val serverAddress = resolveServerAddressOrNull()
        return when {
            // We can't decide without being able to resolve the server address
            serverAddress == null -> StreamConfiguration.STREAM_CFG_AUTO
            // If the address is in the NAT64 prefix, always treat it as remote
            inNat64Prefix(linkProperties, serverAddress) -> StreamConfiguration.STREAM_CFG_REMOTE
            hasOnLinkRoute(linkProperties, serverAddress) -> StreamConfiguration.STREAM_CFG_LOCAL
            else -> null
        }
    }

    fun resolveServerAddressOrNull(): InetAddress? =
        try {
            resolveServerAddress()
        } catch (e: IOException) {
            BorealisLog.w(
                LogTag.LAUNCH,
                "could not resolve the server address",
                "error" to e.javaClass.simpleName,
            )
            null
        }

    private fun inNat64Prefix(linkProperties: LinkProperties, serverAddress: InetAddress): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            linkProperties.nat64Prefix?.contains(serverAddress) == true

    // We _should_ stop after the first matching route, but for some reason Android doesn't always
    // report IPv6 routes in descending order of specificity and metric. To handle that case, we
    // enumerate all matching routes, assuming that an on-link route will always be preferred.
    private fun hasOnLinkRoute(
        linkProperties: LinkProperties,
        serverAddress: InetAddress,
    ): Boolean =
        linkProperties.routes.any { route ->
            !isSkipped(route) && route.matches(serverAddress) && isOnLink(route)
        }

    // Skip non-unicast routes (which are all we get prior to Android 13)
    private fun isSkipped(route: RouteInfo): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && route.type != RouteInfo.RTN_UNICAST

    // If there's no gateway, this is an on-link destination
    private fun isOnLink(route: RouteInfo): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // We want to use hasGateway() because getGateway() doesn't adhere to documented
            // behavior of returning null for on-link addresses.
            !route.hasGateway()
        } else {
            // getGateway() is documented to return null for on-link destinations, but it actually
            // returns the unspecified address (0.0.0.0 or ::).
            val gateway = route.gateway
            gateway == null || gateway.isAnyLocalAddress
        }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 1000
    }
}
