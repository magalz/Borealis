package com.limelight.binding.input

import android.util.SparseArray
import androidx.core.util.size

// The pads of one kind by id. A SparseArray is safe only on the thread that writes it: a remove
// leaves a gc() that moves the entries in place at the next size() or valueAt(), so a thread
// that reads meanwhile skips a pad or finds a hole. The writers use the SparseArray itself
// (put, remove, and get by id on the main thread), one at a time. Only put and delete publish a
// snapshot, an array that nothing changes again, and every other read goes through it, with
// no lock and no allocation. The other mutators of SparseArray (append, clear, removeAt,
// setValueAt) do not publish: they must not be used on it.
internal class ContextList<T : ControllerHandler.GenericControllerContext>(
    private val step: () -> Runnable?
) : SparseArray<T>() {
    @Volatile
    var snapshot: Array<Any?> = arrayOfNulls(0)
        private set

    override fun put(key: Int, value: T) {
        super.put(key, value)
        publish()
    }

    // remove(key) is the alias of delete(key)
    override fun delete(key: Int) {
        super.delete(key)
        publish()
    }

    private fun publish() {
        snapshot = Array<Any?>(size) { valueAt(it) }
    }

    // The pad with the id, which is its key, for the threads that do not write
    fun find(id: Int): T? {
        for (candidate in snapshot) {
            // The snapshot is an Array<Any?> that only publish() writes, with values of type T
            @Suppress("UNCHECKED_CAST") val context = candidate as T
            if (context.id == id) {
                return context
            }
        }
        return null
    }

    fun hasAny() = snapshot.isNotEmpty()

    // A loop over the pads of a list, on the snapshot that was current when it began, on any
    // thread: a pad that is added or leaves meanwhile does not change what the loop sees
    inline fun forEachValue(action: (T) -> Unit) {
        val contexts = snapshot
        var i = 0
        while (i < contexts.size) {
            step()?.run()
            // The snapshot is an Array<Any?> that only publish() writes, with values of type T
            @Suppress("UNCHECKED_CAST") val context = contexts[i] as T
            action(context)
            i++
        }
    }
}
