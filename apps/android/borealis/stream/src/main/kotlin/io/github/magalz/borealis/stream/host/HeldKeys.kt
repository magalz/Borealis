package io.github.magalz.borealis.stream.host

/**
 * The keys (Windows virtual-key codes) sent down to the PC and not yet up, released when the chrome
 * takes the input, the input is let go or a chord eats a key up. Safe from any thread.
 */
class HeldKeys {
    private val keys = LinkedHashSet<Int>()

    /** [vk] went down; a key pressed again counts at its latest press. */
    @Synchronized
    fun down(vk: Int) {
        keys.remove(vk)
        keys.add(vk)
    }

    /** [vk] went up. */
    @Synchronized
    fun up(vk: Int) {
        keys.remove(vk)
    }

    /** Whether [vk] is down. */
    @Synchronized fun isDown(vk: Int): Boolean = vk in keys

    /** Calls [release] for every held key, the last pressed first, and forgets them. */
    fun releaseAll(release: (Int) -> Unit) {
        val held = synchronized(this) { keys.toList().asReversed().also { keys.clear() } }
        held.forEach(release)
    }
}
