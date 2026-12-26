package io.github.magalz.borealis.stream.game

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

private const val HERE = "io.github.magalz.borealis.stream.game"

private class Drawer {
    private var coins = 1
    var label = "drawer"
    val shared = "a reference"
    private val pairs = 2

    private fun count(): Int = coins + pairs

    private fun open(): Int = coins
}

private class Shelf {
    private val pairs = 3
    val shared = "a reference"

    private fun open(): Int = pairs
}

private class Desk {
    val drawer = Drawer()
    private val again = drawer
    lateinit var later: Drawer
    var shared = "the value"
    var label = "desk"
    private val foreign = java.util.ArrayList<String>()

    private fun open(): Int = 0
}

private class Cupboard {
    private val drawer = Drawer()
    private val shelf = Shelf()
}

/**
 * The search of `GameRig` for a private member, in the root or in an object that the root holds.
 */
internal class MemberHoldersTest {
    private val desk = Desk()

    @Test
    fun `a field of the root is read in the root, whatever holds a reference of that name`() {
        assertThat(desk.fieldHolder("shared", HERE)).isSameInstanceAs(desk)
    }

    @Test
    fun `a field that the root does not declare is read in the object that holds it`() {
        assertThat(desk.fieldHolder("coins", HERE)).isSameInstanceAs(desk.drawer)
    }

    @Test
    fun `a field that can be written in the root and in a held object fails`() {
        val failure =
            assertThrows(IllegalStateException::class.java) { desk.fieldHolder("label", HERE) }

        assertThat(failure).hasMessageThat().contains("label has two homes: [Desk] and [Drawer]")
    }

    @Test
    fun `a field that two held objects declare fails and names them`() {
        val failure =
            assertThrows(IllegalStateException::class.java) {
                Cupboard().fieldHolder("pairs", HERE)
            }

        assertThat(failure).hasMessageThat().contains("field pairs, found [Drawer, Shelf]")
    }

    @Test
    fun `a field that nobody declares fails`() {
        val failure =
            assertThrows(IllegalStateException::class.java) { desk.fieldHolder("socks", HERE) }

        assertThat(failure).hasMessageThat().contains("field socks, found []")
    }

    @Test
    fun `an object of another package is not searched`() {
        val failure =
            assertThrows(IllegalStateException::class.java) { desk.fieldHolder("size", HERE) }

        assertThat(failure).hasMessageThat().contains("field size, found []")
    }

    @Test
    fun `a function of the root is called in the root`() {
        assertThat(desk.methodHolder("open", HERE)).isSameInstanceAs(desk)
    }

    @Test
    fun `a function that the root does not declare is called in the object that has it`() {
        assertThat(desk.methodHolder("count", HERE)).isSameInstanceAs(desk.drawer)
    }

    @Test
    fun `a function that two held objects declare fails`() {
        assertThrows(IllegalStateException::class.java) { Cupboard().methodHolder("open", HERE) }
    }

    @Test
    fun `a function that nobody declares fails`() {
        assertThrows(IllegalStateException::class.java) { desk.methodHolder("close", HERE) }
    }
}
