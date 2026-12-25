package com.limelight.computers

import android.content.Context
import java.util.concurrent.atomic.AtomicInteger

// The saved list and the count of those who use it: the last one who gives its reference back
// closes it.
internal class HostDatabase {
    lateinit var dbManager: ComputerDatabaseManager
        private set

    private val dbRefCount = AtomicInteger(0)

    // Opens the list with the first reference, which the service gives back when it is destroyed.
    fun open(service: Context) {
        dbManager = ComputerDatabaseManager(service)
        dbRefCount.set(1)
    }

    // The count is checked and raised in one step: a release that closes the database cannot come
    // in between, so a reference is never handed out on a closed database.
    fun getLocalDatabaseReference(): Boolean {
        while (true) {
            val count = dbRefCount.get()
            if (count == 0) {
                return false
            }

            if (dbRefCount.compareAndSet(count, count + 1)) {
                return true
            }
        }
    }

    fun releaseLocalDatabaseReference() {
        if (dbRefCount.decrementAndGet() == 0) {
            dbManager.close()
        }
    }
}
