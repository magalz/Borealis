package com.limelight.computers

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.database.sqlite.SQLiteException
import android.net.ConnectivityManager
import android.net.Network
import android.os.Binder
import android.os.IBinder
import android.os.SystemClock
import com.limelight.LimeLog
import com.limelight.binding.PlatformBinding
import com.limelight.discovery.DiscoveryService
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.NvHTTP
import com.limelight.nvstream.http.PairingManager
import com.limelight.nvstream.mdns.MdnsComputer
import com.limelight.nvstream.mdns.MdnsDiscoveryListener
import com.limelight.utils.CacheHelper
import com.limelight.utils.ServerHelper
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogTag
import java.io.IOException
import java.io.StringReader
import java.net.Inet4Address
import java.util.LinkedList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import org.xmlpull.v1.XmlPullParserException

// Kept (BORE-178): Object.wait and Object.notify are not members of Kotlin's Any; the casts are
// the only call path.
@Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
class ComputerManagerService : Service() {
    private val binder = ComputerManagerBinder()

    private val pollingTuples = LinkedList<PollingTuple>()
    private var listener: ComputerManagerListener? = null
    @Volatile private var pollingActive = false

    // Built with the service, which has no context yet: they keep the reference and use nothing of
    // it until they are asked.
    private val database = HostDatabase()
    private val parallelPoll = ParallelPoll(this)
    private val externalAddress = ExternalAddress(this)
    private val hostPolls = HostPolls(database, parallelPoll, externalAddress) { listener }

    // pollingActive and the call into discovery that follows it are one step: the start that begins
    // polling, the stop that ends it and the restart that follows a removal never run together, so
    // a restart that read pollingActive before the stop cannot start discovery after it. This does
    // not keep two discovery threads apart: the discovery agent does that itself. Nothing under the
    // lock waits for a discovery thread, so the unbind on the main thread never waits behind it.
    private val discoveryLock = Any()

    // The adds of the hosts that mDNS finds run one at a time on this executor, in the order they
    // came, and never on the thread of the discovery agent. Tests read it, to wait for the adds
    // that they started.
    internal val discoveryAdds: ExecutorService = Executors.newSingleThreadExecutor { task ->
        Thread(task, DISCOVERY_ADD_THREAD)
    }

    private lateinit var networkCallback: ConnectivityManager.NetworkCallback

    private var discoveryBinder: DiscoveryService.DiscoveryBinder? = null
    private val discoveryServiceConnection: ServiceConnection =
        object : ServiceConnection {
            override fun onServiceConnected(className: ComponentName, binder: IBinder) {
                synchronized(this) {
                    val privateBinder = binder as DiscoveryService.DiscoveryBinder

                    // Set us as the event listener
                    privateBinder.setListener(createDiscoveryListener())

                    // Signal a possible waiter that we're all setup
                    discoveryBinder = privateBinder
                    (this as Object).notifyAll()
                }
            }

            override fun onServiceDisconnected(className: ComponentName) {
                discoveryBinder = null
            }
        }

    private fun createPollingThread(tuple: PollingTuple): Thread {
        val t =
            object : Thread() {
                override fun run() {
                    var offlineCount = 0
                    while (!isInterrupted && pollingActive && tuple.thread === this) {
                        try {
                            // Only allow one request to the machine at a time
                            synchronized(tuple.networkLock) {
                                when (hostPolls.runPoll(tuple.computer, false, offlineCount)) {
                                    PollResult.ONLINE -> {
                                        // Only an answer keeps the polled state of the host from
                                        // timing out: an offline poll does not.
                                        tuple.lastSuccessfulPollMs = SystemClock.elapsedRealtime()
                                        offlineCount = 0
                                    }
                                    PollResult.OFFLINE -> offlineCount = 0
                                    PollResult.UNDECIDED -> {
                                        LimeLog.warning(
                                            "${tuple.computer.name} is offline (try $offlineCount)"
                                        )
                                        offlineCount++
                                    }
                                }
                            }

                            // Wait until the next polling interval
                            Thread.sleep(SERVERINFO_POLLING_PERIOD_MS.toLong())
                        } catch (e: InterruptedException) {
                            break
                        }
                    }
                }
            }
        t.name = "Polling thread for " + tuple.computer.name
        return t
    }

    inner class ComputerManagerBinder : Binder() {
        fun startPolling(listener: ComputerManagerListener) {
            // Without the discovery service this fails before it changes anything. (The Java set
            // the two fields below first, so a failed start left the service polling.)
            val discovery = checkNotNull(discoveryBinder) { "The discovery service is not bound" }

            synchronized(discoveryLock) {
                // Polling is active
                pollingActive = true

                // Set the listener
                this@ComputerManagerService.listener = listener

                // Start mDNS autodiscovery too
                discovery.startDiscovery(MDNS_QUERY_PERIOD_MS)
            }

            synchronized(pollingTuples) {
                for (tuple in pollingTuples) {
                    // Enforce the poll data TTL
                    if (
                        SystemClock.elapsedRealtime() - tuple.lastSuccessfulPollMs >
                            POLL_DATA_TTL_MS
                    ) {
                        LimeLog.info("Timing out polled state for " + tuple.computer.name)
                        tuple.computer.state = ComputerDetails.State.UNKNOWN
                    }

                    // Report this computer initially
                    listener.notifyComputerUpdated(tuple.computer)

                    // This polling thread might already be there
                    if (tuple.thread == null) {
                        val polling = createPollingThread(tuple)
                        tuple.thread = polling
                        polling.start()
                    }
                }
            }
        }

        fun waitForReady() {
            synchronized(discoveryServiceConnection) {
                try {
                    while (discoveryBinder == null) {
                        // Wait for the bind notification
                        (discoveryServiceConnection as Object).wait(DISCOVERY_WAIT_MS)
                    }
                } catch (e: InterruptedException) {
                    BorealisLog.d(
                        LogTag.HOST,
                        "Waiting for the discovery service was interrupted",
                        "error" to e.javaClass.simpleName,
                    )

                    // InterruptedException clears the thread's interrupt status. Since we can't
                    // handle that here, we will re-interrupt the thread to set the interrupt
                    // status back to true.
                    Thread.currentThread().interrupt()
                }
            }
        }

        // An interrupt ends the wait: the Java swallowed it and went on waiting, so a thread that
        // was interrupted spun until the polls ended.
        @Throws(InterruptedException::class)
        fun waitForPollingStopped() {
            while (hostPolls.active() != 0) {
                Thread.sleep(POLLING_STOPPED_WAIT_MS)
            }
        }

        @Throws(InterruptedException::class)
        fun addComputerBlocking(fakeDetails: ComputerDetails): Boolean =
            this@ComputerManagerService.addComputerBlocking(fakeDetails)

        fun removeComputer(computer: ComputerDetails) {
            this@ComputerManagerService.removeComputer(computer)
        }

        fun stopPolling() {
            // Just call the unbind handler to cleanup
            this@ComputerManagerService.onUnbind(null)
        }

        fun createAppListPoller(computer: ComputerDetails): ApplistPoller = ApplistPoller(computer)

        fun getComputer(uuid: String): ComputerDetails? {
            synchronized(pollingTuples) {
                for (tuple in pollingTuples) {
                    if (uuid == tuple.computer.uuid) {
                        return tuple.computer
                    }
                }
            }

            return null
        }

        fun invalidateStateForComputer(uuid: String) {
            synchronized(pollingTuples) {
                for (tuple in pollingTuples) {
                    if (uuid == tuple.computer.uuid) {
                        // We need the network lock to prevent a concurrent poll
                        // from wiping this change out
                        synchronized(tuple.networkLock) {
                            tuple.computer.state = ComputerDetails.State.UNKNOWN
                        }
                    }
                }
            }
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        // Stop polling, and mDNS autodiscovery with it
        synchronized(discoveryLock) {
            pollingActive = false
            discoveryBinder?.stopDiscovery()
        }
        synchronized(pollingTuples) {
            for (tuple in pollingTuples) {
                val polling = tuple.thread
                if (polling != null) {
                    // Interrupt and remove the thread
                    polling.interrupt()
                    tuple.thread = null
                }
            }
        }

        // Remove the listener
        listener = null

        return false
    }

    private fun createDiscoveryListener(): MdnsDiscoveryListener =
        object : MdnsDiscoveryListener {
            // The discovery agent calls this on its own thread (on API 34 and later the one thread
            // that answers every resolve), so nothing here may wait for the network: the Java
            // polled the host on this thread, and every other host waited.
            override fun notifyComputerAdded(computer: MdnsComputer) {
                val details = ComputerDetails()

                // Populate the computer template with mDNS info
                val localAddress = computer.localAddress
                if (localAddress != null) {
                    details.localAddress =
                        ComputerDetails.AddressTuple(localAddress.hostAddress, computer.port)
                }
                val ipv6Address = computer.ipv6Address
                if (ipv6Address != null) {
                    details.ipv6Address =
                        ComputerDetails.AddressTuple(ipv6Address.hostAddress, computer.port)
                }

                // Since we're on the same network, we can use STUN to find
                // our WAN address, which is also very likely the WAN address
                // of the PC. We can use this later to connect remotely.
                val findExternalAddress = localAddress is Inet4Address

                // The service adds one host at a time. After the service is destroyed the host is
                // dropped: the agent gets no exception.
                try {
                    discoveryAdds.execute { addDiscoveredComputer(details, findExternalAddress) }
                } catch (ignored: RejectedExecutionException) {
                    LimeLog.info("Dropping an auto-discovered PC: the service is destroyed")
                }
            }

            override fun notifyDiscoveryFailure(e: Exception) {
                BorealisLog.w(
                    LogTag.HOST,
                    "mDNS discovery failed",
                    "error" to e.javaClass.simpleName,
                )
            }
        }

    // Runs on the executor of the adds. Destroying the service interrupts it: the add ends without
    // a trace, and the interrupt stays for the executor. Any other exception ends the add alone,
    // so that the thread is there for the next host; only its class is logged, because its message
    // can carry what a saved row holds.
    // Kept (BORE-100): the database wraps unreadable saved addresses in a bare RuntimeException, so
    // this catch must stay generic; one add must not end the thread.
    @Suppress("TooGenericExceptionCaught")
    private fun addDiscoveredComputer(details: ComputerDetails, findExternalAddress: Boolean) {
        try {
            if (findExternalAddress) {
                externalAddress.populateExternalAddress(details)
            }

            // Kick off a blocking serverinfo poll on this machine
            if (!addComputerBlocking(details)) {
                LimeLog.warning("Auto-discovered PC failed to respond: $details")
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (e: RuntimeException) {
            LimeLog.severe("Could not add an auto-discovered PC: ${e.javaClass.simpleName}")
        }
    }

    // A host without an id is left out of the list, so that no host in it is without one. (The Java
    // listed it, and a later add threw a NullPointerException on its missing id.)
    private fun addTuple(details: ComputerDetails) {
        val uuid = details.uuid
        if (uuid == null) {
            LimeLog.warning("Leaving a host out of the list: it has no id")
            return
        }

        synchronized(pollingTuples) {
            for (tuple in pollingTuples) {
                // Check if this is the same computer
                if (tuple.computer.uuid == uuid) {
                    // Update the saved computer with potentially new details
                    tuple.computer.update(details)

                    // Start a polling thread if polling is active
                    if (pollingActive && tuple.thread == null) {
                        val polling = createPollingThread(tuple)
                        tuple.thread = polling
                        polling.start()
                    }

                    // Found an entry so we're done
                    return
                }
            }

            // If we got here, we didn't find an entry
            val tuple = PollingTuple(details, null)
            if (pollingActive) {
                tuple.thread = createPollingThread(tuple)
            }
            pollingTuples.add(tuple)
            tuple.thread?.start()
        }
    }

    @Throws(InterruptedException::class)
    fun addComputerBlocking(fakeDetails: ComputerDetails): Boolean {
        // Block while we try to fill the details

        // We cannot use runPoll() here because it will attempt to persist the state of the machine
        // in the database, which would be bad because we don't have our pinned cert loaded yet.
        val answered = parallelPoll.pollComputer(fakeDetails)
        if (answered) {
            // See if we have record of this PC to pull its pinned cert. The poll set the id of
            // fakeDetails, so a saved computer without one is not this PC.
            synchronized(pollingTuples) {
                for (tuple in pollingTuples) {
                    if (tuple.computer.uuid == fakeDetails.uuid) {
                        fakeDetails.serverCert = tuple.computer.serverCert
                        break
                    }
                }
            }

            // Poll again, possibly with the pinned cert, to get accurate pairing information.
            // This will insert the host into the database too.
            hostPolls.runPoll(fakeDetails, true, 0)
        }

        // If a poll got an answer and the poll that saves the host did not find it offline, it was
        // successful. The state that the caller handed over says nothing: the Java read it, and
        // listed a host that never answered if it was handed over as online.
        if (answered && fakeDetails.state == ComputerDetails.State.ONLINE) {
            LimeLog.info("New PC (${fakeDetails.name}) is UUID ${fakeDetails.uuid}")

            // Start a polling thread for this machine
            addTuple(fakeDetails)
            return true
        } else {
            return false
        }
    }

    fun removeComputer(computer: ComputerDetails) {
        if (!database.getLocalDatabaseReference()) {
            return
        }

        // The reference goes back on every way out, a throw of the database included.
        try {
            // Remove it from the database
            database.dbManager.deleteComputer(computer)

            synchronized(pollingTuples) {
                // Remove the computer from the computer list
                for (tuple in pollingTuples) {
                    if (tuple.computer.uuid == computer.uuid) {
                        val polling = tuple.thread
                        if (polling != null) {
                            // Interrupt the thread on this entry
                            polling.interrupt()
                            tuple.thread = null
                        }
                        pollingTuples.remove(tuple)
                        break
                    }
                }
            }

            // Discovery announces a computer once: let it announce this one again
            val discovery = discoveryBinder
            discovery?.forget(computer)

            // The platform reports a found service once, so while polling discovery starts over.
            // Under the lock of the start and of the unbind, so that the restart is never after
            // the stop that ends polling and never in the middle of the start that begins it.
            if (discovery != null) {
                synchronized(discoveryLock) {
                    if (pollingActive) {
                        discovery.stopDiscovery()
                        discovery.startDiscovery(MDNS_QUERY_PERIOD_MS)
                    }
                }
            }
        } finally {
            database.releaseLocalDatabaseReference()
        }
    }

    override fun onCreate() {
        // Bind to the discovery service
        bindService(
            Intent(this, DiscoveryService::class.java),
            discoveryServiceConnection,
            Context.BIND_AUTO_CREATE,
        )

        // Initialize the DB
        database.open(this)

        // Grab known machines into our computer list
        if (!database.getLocalDatabaseReference()) {
            return
        }

        // A database that cannot be read must not stop the service: it starts with no hosts.
        val savedComputers =
            try {
                database.dbManager.getAllComputers()
            } catch (e: SQLiteException) {
                LimeLog.severe("Could not read the saved hosts: ${e.message}")
                emptyList()
            }

        for (computer in savedComputers) {
            // Add tuples for each computer
            addTuple(computer)
        }

        database.releaseLocalDatabaseReference()

        // Monitor for network changes to invalidate our PC state
        networkCallback =
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    LimeLog.info("Resetting PC state for new available network")
                    synchronized(pollingTuples) {
                        for (tuple in pollingTuples) {
                            tuple.computer.state = ComputerDetails.State.UNKNOWN
                            listener?.notifyComputerUpdated(tuple.computer)
                        }
                    }
                }

                override fun onLost(network: Network) {
                    LimeLog.info("Offlining PCs due to network loss")
                    synchronized(pollingTuples) {
                        for (tuple in pollingTuples) {
                            tuple.computer.state = ComputerDetails.State.OFFLINE
                            listener?.notifyComputerUpdated(tuple.computer)
                        }
                    }
                }
            }

        val connMgr = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        connMgr.registerDefaultNetworkCallback(networkCallback)
    }

    override fun onDestroy() {
        discoveryAdds.shutdownNow()

        val connMgr = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        connMgr.unregisterNetworkCallback(networkCallback)

        if (discoveryBinder != null) {
            // Unbind from the discovery service
            unbindService(discoveryServiceConnection)
        }

        // FIXME Should await termination here but we have timeout issues in HttpURLConnection

        // Remove the initial DB reference
        database.releaseLocalDatabaseReference()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    inner class ApplistPoller(private val computer: ComputerDetails) {
        private var thread: Thread? = null
        private val pollEvent = Any()
        private var receivedAppList = false

        fun pollNow() {
            synchronized(pollEvent) { (pollEvent as Object).notify() }
        }

        private fun waitPollingDelay(): Boolean {
            try {
                synchronized(pollEvent) {
                    if (receivedAppList) {
                        // If we've already reported an app list successfully,
                        // wait the full polling period
                        (pollEvent as Object).wait(APPLIST_POLLING_PERIOD_MS.toLong())
                    } else {
                        // If we've failed to get an app list so far, retry much earlier
                        (pollEvent as Object).wait(APPLIST_FAILED_POLLING_RETRY_MS.toLong())
                    }
                }
            } catch (ignored: InterruptedException) {
                return false
            }

            val polling = thread
            return polling != null && !polling.isInterrupted
        }

        private fun getPollingTuple(details: ComputerDetails): PollingTuple? {
            synchronized(pollingTuples) {
                for (tuple in pollingTuples) {
                    // The Java called equals on the id of the computer, which the poller has
                    // checked, so a computer without one threw a NullPointerException.
                    if (checkNotNull(details.uuid) == tuple.computer.uuid) {
                        return tuple
                    }
                }
            }

            return null
        }

        // Polls the app list once, and returns how many empty lists came in a row after the poll.
        // A poll that fails leaves the count as it was.
        private fun pollAppList(emptyAppListResponses: Int): Int {
            if (!canPoll()) {
                return emptyAppListResponses
            }

            return try {
                fetchAppList(emptyAppListResponses)
            } catch (e: IOException) {
                BorealisLog.d(
                    LogTag.HOST,
                    "app list poll failed",
                    "error" to e.javaClass.simpleName,
                )
                emptyAppListResponses
            } catch (e: XmlPullParserException) {
                BorealisLog.d(
                    LogTag.HOST,
                    "app list poll failed",
                    "error" to e.javaClass.simpleName,
                )
                emptyAppListResponses
            }
        }

        // A host that is not online or not paired is not polled: the listener is told about it
        // again, whether or not the poller is still running.
        private fun canPoll(): Boolean {
            // Can't poll if it's not online or paired
            if (
                computer.state != ComputerDetails.State.ONLINE ||
                    computer.pairState != PairingManager.PairState.PAIRED
            ) {
                listener?.notifyComputerUpdated(computer)
                return false
            }

            // Can't poll if there's no UUID yet
            return computer.uuid != null
        }

        @Throws(IOException::class, XmlPullParserException::class)
        private fun fetchAppList(emptyAppListResponses: Int): Int {
            val tuple = getPollingTuple(computer)

            val http =
                NvHTTP(
                    ServerHelper.getCurrentAddressFromComputer(computer),
                    computer.httpsPort,
                    computer.serverCert,
                    PlatformBinding.getCryptoProvider(this@ComputerManagerService),
                )

            val appList =
                if (tuple != null) {
                    // If we're polling this machine too, grab the network lock
                    // while doing the app list request to prevent other
                    // requests from being issued in the meantime.
                    synchronized(tuple.networkLock) { http.getAppListRaw() }
                } else {
                    // No polling is happening now, so we just call it directly
                    http.getAppListRaw()
                }

            var emptyResponses = emptyAppListResponses
            val list = NvHTTP.getAppListByReader(StringReader(appList))
            if (list.isEmpty()) {
                LimeLog.warning("Empty app list received from ${computer.uuid}")

                // The app list might actually be empty, so if we get an empty
                // response a few times in a row, we'll go ahead and believe it.
                emptyResponses++
            }
            if (list.isNotEmpty() || emptyResponses >= EMPTY_LIST_THRESHOLD) {
                // Reset empty count if it wasn't empty this time
                if (list.isNotEmpty()) {
                    emptyResponses = 0
                }

                keepAppList(appList)
            }

            return emptyResponses
        }

        // Keeps an app list that is believed: in the cache, on the computer and, while the poller
        // runs, told to the listener.
        private fun keepAppList(appList: String) {
            writeAppListCache(appList)

            // Update the computer
            computer.rawAppList = appList
            receivedAppList = true

            // Notify that the app list has been updated
            // and ensure that the thread is still active
            val notified = listener
            if (notified != null && thread != null) {
                notified.notifyComputerUpdated(computer)
            }
        }

        private fun writeAppListCache(appList: String) {
            // Open the cache file
            try {
                CacheHelper.openCacheFileForOutput(cacheDir, "applist", computer.uuid).use {
                    cacheOut ->
                    CacheHelper.writeStringToOutputStream(cacheOut, appList)
                }
            } catch (e: IOException) {
                BorealisLog.w(
                    LogTag.HOST,
                    "could not write the app list cache",
                    "error" to e.javaClass.simpleName,
                )
            }
        }

        fun start() {
            // A poller that runs is not started again: the Java started a second thread, and stop
            // ended only the last one, so the first polled for good.
            if (thread != null) {
                return
            }

            val polling =
                object : Thread() {
                    override fun run() {
                        // The count of empty lists in a row belongs to this thread: a poller that
                        // is stopped and started again counts from zero.
                        var emptyAppListResponses = 0
                        do {
                            emptyAppListResponses = pollAppList(emptyAppListResponses)
                        } while (waitPollingDelay())
                    }
                }
            thread = polling
            polling.name = "App list polling thread for " + computer.name
            polling.start()
        }

        fun stop() {
            val polling = thread
            if (polling != null) {
                polling.interrupt()

                // Don't join here because we might be blocked on network I/O

                thread = null
            }
        }
    }

    private companion object {
        private const val SERVERINFO_POLLING_PERIOD_MS = 1500
        private const val APPLIST_POLLING_PERIOD_MS = 30000
        private const val APPLIST_FAILED_POLLING_RETRY_MS = 2000
        private const val MDNS_QUERY_PERIOD_MS = 1000
        private const val EMPTY_LIST_THRESHOLD = 3
        private const val POLL_DATA_TTL_MS = 30000

        // The waits of the binder, in milliseconds.
        private const val DISCOVERY_WAIT_MS = 1000L
        private const val POLLING_STOPPED_WAIT_MS = 250L

        private const val DISCOVERY_ADD_THREAD = "mDNS add thread"
    }
}

internal class PollingTuple(
    @JvmField val computer: ComputerDetails,
    @JvmField var thread: Thread?,
) {
    @JvmField val networkLock = Any()
    // The polling thread writes it under networkLock and startPolling reads it under pollingTuples.
    @Volatile @JvmField var lastSuccessfulPollMs: Long = 0
}
