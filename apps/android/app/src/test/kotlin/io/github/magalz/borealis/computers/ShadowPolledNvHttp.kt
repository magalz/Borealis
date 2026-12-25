package io.github.magalz.borealis.computers

import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.NvHTTP
import java.util.concurrent.CopyOnWriteArrayList
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.util.reflector.Direct
import org.robolectric.util.reflector.ForType
import org.robolectric.util.reflector.Reflector.reflector

/**
 * Records whether each poll of the computer manager asks `NvHTTP` to take the host as likely
 * online, which gives it more time to answer, and then lets the real call run. Call [reset] before
 * each test.
 *
 * Use it with `@Config(shadows = [ShadowPolledNvHttp::class])`.
 */
@Implements(NvHTTP::class)
class ShadowPolledNvHttp {
    /** One poll: the name of the thread that made it, which names the address, and the flag. */
    data class Poll(val thread: String, val likelyOnline: Boolean)

    @ForType(NvHTTP::class)
    private interface Real {
        @Direct fun getComputerDetails(likelyOnline: Boolean): ComputerDetails
    }

    // Robolectric sets the field when it makes the shadow, so it cannot be a val.
    @Suppress("VarCouldBeVal") @RealObject private lateinit var real: NvHTTP

    @Suppress("unused")
    @Implementation
    fun getComputerDetails(likelyOnline: Boolean): ComputerDetails {
        polls += Poll(Thread.currentThread().name, likelyOnline)
        return reflector(Real::class.java, real).getComputerDetails(likelyOnline)
    }

    companion object {
        val polls = CopyOnWriteArrayList<Poll>()

        fun reset() {
            polls.clear()
        }
    }
}
