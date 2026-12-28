package io.github.magalz.borealis.stream.host

/**
 * The keys (Windows virtual-key codes, with the flags of their press) sent down to the PC and not
 * yet up, released when the chrome takes the input, the input is let go or a chord eats a key up.
 * The PC tells the keys that it has down apart by both. Safe from any thread.
 */
class HeldKeys {
    private val keys = LinkedHashSet<Int>()

    /** [vk] went down with [flags]; a key pressed again counts at its latest press. */
    @Synchronized
    fun down(vk: Int, flags: Byte) {
        val key = noteOf(vk, flags)
        keys.remove(key)
        keys.add(key)
    }

    /** [vk] went up with [flags]. */
    @Synchronized
    fun up(vk: Int, flags: Byte) {
        keys.remove(noteOf(vk, flags))
    }

    /** Whether [vk] is down with [flags]. */
    @Synchronized fun isDown(vk: Int, flags: Byte): Boolean = noteOf(vk, flags) in keys

    /** Calls [release] for every held key, the last pressed first, and forgets them. */
    fun releaseAll(release: (vk: Int, flags: Byte) -> Unit) {
        val held = synchronized(this) { keys.toList().asReversed().also { keys.clear() } }
        held.forEach { release(it and VK_MASK, (it shr FLAGS_SHIFT).toByte()) }
    }

    // A virtual-key code is one byte, so the flags go above it
    private fun noteOf(vk: Int, flags: Byte): Int = (flags.toInt() shl FLAGS_SHIFT) or vk

    private companion object {
        const val FLAGS_SHIFT = 8
        const val VK_MASK = 0xFF
    }
}
