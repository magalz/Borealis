package com.limelight.computers

import com.limelight.nvstream.http.ComputerDetails
import java.util.concurrent.atomic.AtomicInteger

// How a poll ended, for the thread that counts the polls that failed in a row.
internal enum class PollResult {
    // The host answered, and the listener was told.
    ONLINE,

    // Enough polls failed in a row: the host is offline. The listener was told if that is a
    // change, so a host that stays down is announced once.
    OFFLINE,

    // No verdict: too few polls failed yet, the host is not saved any more, or the database is
    // closed. The listener was not told.
    UNDECIDED,
}

// The poll of one host that is saved or being added: it holds a reference to the database while it
// runs, and tells the verdict to the listener of the moment.
internal class HostPolls(
    private val database: HostDatabase,
    private val addresses: ParallelPoll,
    private val externalAddress: ExternalAddress,
    private val listener: () -> ComputerManagerListener?,
) {
    private val activePolls = AtomicInteger(0)

    // How many polls run or decide right now.
    fun active(): Int = activePolls.get()

    // Polls the host once and tells the listener what it learned: an online host after every poll,
    // so a change of its game, pair state, name or app list arrives; an offline host when its
    // state changes.
    @Throws(InterruptedException::class)
    fun runPoll(details: ComputerDetails, newPc: Boolean, offlineCount: Int): PollResult {
        if (!database.getLocalDatabaseReference()) {
            return PollResult.UNDECIDED
        }

        // The reference goes back on every way out, a throw of the database or of the listener
        // included.
        try {
            return pollAndReport(details, newPc, offlineCount)
        } finally {
            database.releaseLocalDatabaseReference()
        }
    }

    // Two things differ from the Java: runPoll gives the reference back (the Java kept it when the
    // database or the listener threw), and a host that is offline already is not told again (the
    // Java told it every fourth failed poll).
    @Throws(InterruptedException::class)
    private fun pollAndReport(
        details: ComputerDetails,
        newPc: Boolean,
        offlineCount: Int,
    ): PollResult {
        val wasOffline = pollForVerdict(details, newPc, offlineCount) ?: return PollResult.UNDECIDED

        // If it's online, update our persistent state
        if (details.state == ComputerDetails.State.ONLINE && !saveOnlineComputer(details, newPc)) {
            return PollResult.UNDECIDED
        }

        // Don't call the listener if this is a failed lookup of a new PC, or if the host was
        // offline already: it was told, and its state did not change.
        val online = details.state == ComputerDetails.State.ONLINE
        if (online || (!newPc && !wasOffline)) {
            listener()?.notifyComputerUpdated(details)
        }

        return if (online) PollResult.ONLINE else PollResult.OFFLINE
    }

    // Polls the machine, and counts the poll as active while it runs and while it decides. A poll
    // that found no host is a verdict only after enough of them failed in a row, or for a new host
    // at once: then the host is offline, and the result says whether it was offline already (a host
    // that answered was not). The result is null when there is no verdict yet; the host is left as
    // it was.
    @Throws(InterruptedException::class)
    private fun pollForVerdict(
        details: ComputerDetails,
        newPc: Boolean,
        offlineCount: Int,
    ): Boolean? {
        val pollTriesBeforeOffline =
            if (details.state == ComputerDetails.State.UNKNOWN) {
                INITIAL_POLL_TRIES
            } else {
                OFFLINE_POLL_TRIES
            }

        activePolls.incrementAndGet()

        // Poll the machine
        var wasOffline = false
        try {
            if (!addresses.pollComputer(details)) {
                if (!newPc && offlineCount < pollTriesBeforeOffline) {
                    // Return without calling the listener
                    return null
                }

                wasOffline = details.state == ComputerDetails.State.OFFLINE
                details.state = ComputerDetails.State.OFFLINE
            }
        } finally {
            activePolls.decrementAndGet()
        }

        return wasOffline
    }

    // Saves a host that answered, and says whether it was saved: a host that is not new and is not
    // in the database any more was removed after the poll was issued, and is left alone.
    private fun saveOnlineComputer(details: ComputerDetails, newPc: Boolean): Boolean {
        val existingComputer = database.dbManager.getComputerByUUID(details.uuid)

        // Check if it's in the database because it could have been
        // removed after this was issued
        if (!newPc && existingComputer == null) {
            // It's gone
            return false
        }

        // If we already have an entry for this computer in the DB, we must
        // combine the existing data with this new data (which may be partially available
        // due to detecting the PC via mDNS) without the saved external address. If we
        // write to the DB without doing this first, we can overwrite our existing data.
        if (existingComputer != null) {
            existingComputer.update(details)
            database.dbManager.updateComputer(existingComputer)
        } else {
            externalAddress.populateExternalAddressOfSiteLocalHost(details)
            database.dbManager.updateComputer(details)
        }

        return true
    }

    private companion object {
        private const val OFFLINE_POLL_TRIES = 3
        private const val INITIAL_POLL_TRIES = 2
    }
}
