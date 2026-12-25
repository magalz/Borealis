package com.limelight.binding.video

import com.google.common.truth.Truth.assertThat
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertThrows
import org.junit.Test

/** The accessor of the private members of the renderer, on plain objects made for it. */
class RendererMembersTest {
    private class Engine {
        var speed = 3
        var label: String? = null

        fun start() = "started at $speed"
    }

    private class Wheel {
        var speed = 4

        fun turn() = "turned"
    }

    private class Car(wheel: Wheel? = null) {
        var seats = 5
        var engine = Engine()
        var sameEngine = engine
        var spare = wheel
        var counter = AtomicInteger()
    }

    @Test
    fun `a member of the object itself is read and written`() {
        val car = Car()

        car.writeMember("seats", 2)

        assertThat(car.readMember<Int>("seats")).isEqualTo(2)
    }

    @Test
    fun `a member of a held object of this package is read, written and called`() {
        val car = Car()

        car.writeMember("speed", 7)

        assertThat(car.readMember<Int>("speed")).isEqualTo(7)
        assertThat(car.readMember<String?>("label")).isNull()
        assertThat(car.callMember<String>("start")).isEqualTo("started at 7")
    }

    @Test
    fun `a name that no object has fails and says so`() {
        val car = Car()

        val field = assertThrows(IllegalStateException::class.java) { car.readMember<Int>("doors") }
        val method =
            assertThrows(IllegalStateException::class.java) { car.callMember<String>("stop") }

        assertThat(field)
            .hasMessageThat()
            .isEqualTo("Expected one object with a field doors, found []")
        assertThat(method)
            .hasMessageThat()
            .isEqualTo("Expected one object with a method stop, found []")
    }

    @Test
    fun `a name that two objects have fails and says which`() {
        val car = Car(Wheel())

        val thrown = assertThrows(IllegalStateException::class.java) { car.writeMember("speed", 1) }

        assertThat(thrown)
            .hasMessageThat()
            .isEqualTo("Expected one object with a field speed, found [Engine, Wheel]")
    }

    @Test
    fun `an object of another package is not searched`() {
        val thrown =
            assertThrows(IllegalStateException::class.java) { Car().readMember<Int>("value") }

        assertThat(thrown).hasMessageThat().endsWith("found []")
    }
}
