package io.github.magalz.borealis.stream.host

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class HeldKeysTest {
    private val held = HeldKeys()

    private fun releaseAll(): List<Int> = released().map { it.first }

    private fun released(): List<Pair<Int, Byte>> = buildList {
        held.releaseAll { vk, flags -> add(vk to flags) }
    }

    @Test
    fun `releases the keys that are down in reverse order`() {
        held.down(0xA2, NONE)
        held.down(0xA0, NONE)
        held.down(0x1B, NONE)

        assertThat(releaseAll()).containsExactly(0x1B, 0xA0, 0xA2).inOrder()
    }

    @Test
    fun `a key that went up is not released`() {
        held.down(0xA2, NONE)
        held.down(0x1B, NONE)
        held.up(0x1B, NONE)

        assertThat(releaseAll()).containsExactly(0xA2)
    }

    @Test
    fun `a key pressed twice is released once, at its last press`() {
        held.down(0x41, NONE)
        held.down(0x42, NONE)
        held.down(0x41, NONE)

        assertThat(releaseAll()).containsExactly(0x41, 0x42).inOrder()
    }

    @Test
    fun `releasing clears the keys`() {
        held.down(0x41, NONE)
        releaseAll()

        assertThat(releaseAll()).isEmpty()
    }

    @Test
    fun `a key is down from its press until it goes up or is released`() {
        assertThat(held.isDown(0x41, NONE)).isFalse()

        held.down(0x41, NONE)
        held.down(0x42, NONE)
        assertThat(held.isDown(0x41, NONE)).isTrue()

        held.up(0x41, NONE)
        assertThat(held.isDown(0x41, NONE)).isFalse()
        assertThat(held.isDown(0x42, NONE)).isTrue()

        releaseAll()
        assertThat(held.isDown(0x42, NONE)).isFalse()
    }

    @Test
    fun `nothing is released when no key is down`() {
        assertThat(releaseAll()).isEmpty()
    }

    @Test
    fun `the same key down with other flags is another held key, released with its own flags`() {
        held.down(0xA0, FLAG)
        held.down(0xA0, NONE)

        assertThat(released()).containsExactly(0xA0 to NONE, 0xA0 to FLAG).inOrder()
    }

    @Test
    fun `a flag with the high bit comes back as it was, with its key`() {
        held.down(0xFE, HIGH)

        assertThat(released()).containsExactly(0xFE to HIGH)
    }

    @Test
    fun `the up of a key leaves the same key with other flags down`() {
        held.down(0x41, NONE)
        held.down(0x41, FLAG)

        held.up(0x41, FLAG)

        assertThat(held.isDown(0x41, FLAG)).isFalse()
        assertThat(held.isDown(0x41, NONE)).isTrue()
        assertThat(released()).containsExactly(0x41 to NONE)
    }

    @Test
    fun `a key is not down with flags that it did not go down with`() {
        held.down(0x41, FLAG)

        assertThat(held.isDown(0x41, NONE)).isFalse()
    }

    private companion object {
        const val NONE: Byte = 0
        const val FLAG: Byte = 1
        const val HIGH: Byte = -128
    }
}
