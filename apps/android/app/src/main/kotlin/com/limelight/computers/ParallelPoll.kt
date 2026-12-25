package com.limelight.computers

import android.content.Context
import com.limelight.LimeLog
import com.limelight.binding.PlatformBinding
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.MalformedAnswerException
import com.limelight.nvstream.http.NvHTTP
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogTag
import java.io.IOException
import org.xmlpull.v1.XmlPullParserException

// The poll of every address of a host at once: the first that answers, in the order of precedence,
// wins.
// Kept (BORE-178): Object.wait and Object.notify are not members of Kotlin's Any; the casts are
// the only call path.
@Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
internal class ParallelPoll(private val service: Context) {
    private fun tryPollIp(
        details: ComputerDetails,
        address: ComputerDetails.AddressTuple,
    ): ComputerDetails? =
        try {
            // If the current address's port number matches the active address's port number, we
            // can also assume the HTTPS port will also match. This assumption is currently safe
            // because Sunshine sets all ports as offsets from the base HTTP port and doesn't allow
            // custom HttpsPort responses for WAN vs LAN.
            val activeAddress = details.activeAddress
            val portMatchesActiveAddress =
                details.state == ComputerDetails.State.ONLINE &&
                    activeAddress != null &&
                    address.port == activeAddress.port

            val http =
                NvHTTP(
                    address,
                    if (portMatchesActiveAddress) details.httpsPort else 0,
                    details.serverCert,
                    PlatformBinding.getCryptoProvider(service),
                )

            // If this PC is currently online at this address, extend the timeouts to allow more
            // time for the PC to respond.
            val isLikelyOnline =
                details.state == ComputerDetails.State.ONLINE && address == details.activeAddress

            val newDetails = http.getComputerDetails(isLikelyOnline)

            // Check if this is the PC we expected
            when {
                details.uuid != null && details.uuid != newDetails.uuid -> {
                    // details.uuid can be null on initial PC add
                    // We got the wrong PC!
                    LimeLog.info("Polling returned the wrong PC!")
                    null
                }
                else -> newDetails
            }
        } catch (e: XmlPullParserException) {
            BorealisLog.d(LogTag.HOST, "poll of a PC failed", "error" to e.javaClass.simpleName)
            null
        } catch (e: MalformedAnswerException) {
            BorealisLog.d(LogTag.HOST, "poll of a PC failed", "error" to e.javaClass.simpleName)
            null
        } catch (ignored: IOException) {
            null
        }

    private class ParallelPollTuple(
        val address: ComputerDetails.AddressTuple?,
        val existingDetails: ComputerDetails,
    ) {
        var complete = false
        var pollingThread: Thread? = null
        var returnedDetails: ComputerDetails? = null

        fun interrupt() {
            pollingThread?.interrupt()
        }
    }

    private fun startParallelPollThread(
        tuple: ParallelPollTuple,
        uniqueAddresses: HashSet<ComputerDetails.AddressTuple>,
    ) {
        // Don't bother starting a polling thread for an address that doesn't exist
        // or if the address has already been polled with an earlier tuple
        val address = tuple.address
        if (address == null || !uniqueAddresses.add(address)) {
            tuple.complete = true
            tuple.returnedDetails = null
            return
        }

        val polling =
            object : Thread() {
                override fun run() {
                    val details = tryPollIp(tuple.existingDetails, address)

                    synchronized(tuple) {
                        tuple.complete = true // Done
                        tuple.returnedDetails = details // Polling result

                        (tuple as Object).notify()
                    }
                }
            }
        tuple.pollingThread = polling
        polling.name = "Parallel Poll - $address - ${tuple.existingDetails.name}"
        polling.start()
    }

    // Waits until the poll of one address has ended. What it found is returned with the address
    // that it was found at, or null when that address gave no answer.
    @Throws(InterruptedException::class)
    private fun awaitParallelPoll(tuple: ParallelPollTuple): ComputerDetails? =
        synchronized(tuple) {
            while (!tuple.complete) {
                (tuple as Object).wait()
            }

            tuple.returnedDetails?.also { it.activeAddress = tuple.address }
        }

    @Throws(InterruptedException::class)
    private fun parallelPollPc(details: ComputerDetails): ComputerDetails? {
        val localInfo = ParallelPollTuple(details.localAddress, details)
        val manualInfo = ParallelPollTuple(details.manualAddress, details)
        val remoteInfo = ParallelPollTuple(details.remoteAddress, details)
        val ipv6Info = ParallelPollTuple(details.ipv6Address, details)

        // These must be started in order of precedence for the deduplication algorithm
        // to result in the correct behavior.
        val uniqueAddresses = HashSet<ComputerDetails.AddressTuple>()
        startParallelPollThread(localInfo, uniqueAddresses)
        startParallelPollThread(manualInfo, uniqueAddresses)
        startParallelPollThread(remoteInfo, uniqueAddresses)
        startParallelPollThread(ipv6Info, uniqueAddresses)

        try {
            // Check local first, then manual, then remote IPv4 and then global IPv6: the first
            // that has an answer is the one, and the others are not waited for.
            return awaitParallelPoll(localInfo)
                ?: awaitParallelPoll(manualInfo)
                ?: awaitParallelPoll(remoteInfo)
                ?: awaitParallelPoll(ipv6Info)
        } finally {
            // Stop any further polling if we've found a working address or we've been
            // interrupted by an attempt to stop polling.
            localInfo.interrupt()
            manualInfo.interrupt()
            remoteInfo.interrupt()
            ipv6Info.interrupt()
        }
    }

    @Throws(InterruptedException::class)
    fun pollComputer(details: ComputerDetails): Boolean {
        // Poll all addresses in parallel to speed up the process
        LimeLog.info(
            "Starting parallel poll for ${details.name} (${details.localAddress}, " +
                "${details.remoteAddress}, ${details.manualAddress}, ${details.ipv6Address})"
        )
        val polledDetails = parallelPollPc(details)
        LimeLog.info("Parallel poll for ${details.name} returned address: ${details.activeAddress}")

        if (polledDetails != null) {
            details.update(polledDetails)
            return true
        } else {
            return false
        }
    }
}
