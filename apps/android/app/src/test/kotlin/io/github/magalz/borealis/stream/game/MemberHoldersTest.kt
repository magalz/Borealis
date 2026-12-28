package io.github.magalz.borealis.stream.game

import com.google.common.truth.Truth.assertThat
import io.github.magalz.borealis.stream.game.holders.FarCrate
import org.junit.Assert.assertThrows
import org.junit.Test

private const val HERE = "io.github.magalz.borealis.stream.game"

/** A class of this package that a class of a subpackage extends, so that it inherits the member. */
internal open class Crate {
    val nails = 1
}

private class Shed {
    val crate = FarCrate()
}

private data class Stamp(val ink: Int = 1)

private class Album {
    val first = Stamp()
    val second = Stamp()
}

private class Tally {
    val modCount = 0

    fun clear() = Unit
}

// Its superclass is outside the package and declares `modCount` and `clear` too.
private class Ledger : java.util.ArrayList<String>() {
    val tally = Tally()
}

private class Safe {
    val ledger = Ledger()
}

// The members are public: the search reads them by reflection, so nothing names most of them.
private class Drawer {
    val coins = 1
    var label = "drawer"
    val shared = "a reference"
    val pairs = 2

    fun count(): Int = coins + pairs

    fun open(): Int = coins
}

private class Shelf {
    val pairs = 3
    val shared = "a reference"

    fun open(): Int = pairs
}

private class Desk {
    val drawer = Drawer()
    val again = drawer
    lateinit var later: Drawer
    var shared = "the value"
    var label = "desk"
    val foreign = java.util.ArrayList<String>()

    fun open(): String = label
}

private class Cupboard {
    val drawer = Drawer()
    val shelf = Shelf()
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

    @Test
    fun `an object of a subpackage is not searched, even for what it inherits from the package`() {
        val failure =
            assertThrows(IllegalStateException::class.java) { Shed().fieldHolder("nails", HERE) }

        assertThat(failure).hasMessageThat().contains("field nails, found []")
    }

    @Test
    fun `two held objects that are equal are still two`() {
        val failure =
            assertThrows(IllegalStateException::class.java) { Album().fieldHolder("ink", HERE) }

        assertThat(failure).hasMessageThat().contains("field ink, found [Stamp, Stamp]")
    }

    @Test
    fun `a member of a superclass outside the package does not make the root win`() {
        val ledger = Ledger()

        assertThat(ledger.fieldHolder("modCount", HERE)).isSameInstanceAs(ledger.tally)
        assertThat(ledger.methodHolder("clear", HERE)).isSameInstanceAs(ledger.tally)
    }

    @Test
    fun `a member of a superclass outside the package is not one of a held object`() {
        val failure =
            assertThrows(IllegalStateException::class.java) { Safe().fieldHolder("modCount", HERE) }

        assertThat(failure).hasMessageThat().contains("field modCount, found []")
    }
}
