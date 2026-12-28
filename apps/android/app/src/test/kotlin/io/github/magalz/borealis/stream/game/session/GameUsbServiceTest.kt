package io.github.magalz.borealis.stream.game.session

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import com.google.common.truth.Truth.assertThat
import com.limelight.UsbDriverLink
import com.limelight.binding.input.driver.UsbDriverService
import io.github.magalz.borealis.host.video.ScheduledTask
import io.github.magalz.borealis.host.video.StreamStartupGuard
import io.github.magalz.borealis.host.video.WatchdogScheduler
import io.github.magalz.borealis.stream.StreamPhase
import io.github.magalz.borealis.stream.game.GameTestBase
import io.github.magalz.borealis.stream.game.phase
import io.github.magalz.borealis.stream.game.serviceMessagesPending
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.ReflectionHelpers

/**
 * The USB driver service that the activity binds when the setting is on: it waits for the first
 * frame of the stream before it shows a permission dialog, so the activity tells it when the
 * picture is up, whichever of the two comes first. The service also tells the activity when a
 * permission dialog opens and closes.
 */
internal class GameUsbServiceTest : GameTestBase() {
    private val component: ComponentName
        get() = ComponentName(rig.application, UsbDriverService::class.java)

    private val connection: ServiceConnection
        get() = rig.field("usbDriverServiceConnection")

    /** Whether the service shows the permission dialogs that it held back. */
    private fun asksNow(service: UsbDriverService): Boolean {
        val requests = ReflectionHelpers.getField<Any>(service, "permissionRequests")
        return ReflectionHelpers.getField(requests, "ready")
    }

    private fun boundService(): UsbDriverService {
        rig.preference("checkbox_usb_driver", true)
        return rig.usbDriverService()
    }

    // The first frame and the service

    @Test
    fun `the first frame tells a connected service that the picture is up`() {
        val service = boundService()
        rig.create()
        rig.game.connectionStarted()
        assertThat(asksNow(service)).isFalse()

        rig.firstFrame()
        ShadowLooper.idleMainLooper()

        assertThat(asksNow(service)).isTrue()
    }

    @Test
    fun `a service that connects before the first frame is not told that the picture is up`() {
        val service = boundService()

        rig.create()
        rig.game.connectionStarted()
        ShadowLooper.idleMainLooper()

        assertThat(asksNow(service)).isFalse()
    }

    @Test
    fun `a service that connects after the first frame is told at once`() {
        rig.create()
        rig.game.connectionStarted()
        rig.firstFrame()
        val service = rig.usbDriverService()

        connection.onServiceConnected(component, service.onBind(Intent()))
        ShadowLooper.idleMainLooper()

        assertThat(asksNow(service)).isTrue()
        assertThat(rig.field<Boolean>("connectedToUsbDriverService")).isTrue()
    }

    @Test
    fun `a service that connects to an activity that has no first frame yet is held back`() {
        rig.create()
        val service = rig.usbDriverService()

        connection.onServiceConnected(component, service.onBind(Intent()))
        ShadowLooper.idleMainLooper()

        assertThat(asksNow(service)).isFalse()
        assertThat(ReflectionHelpers.getField<Any?>(service, "listener"))
            .isSameInstanceAs(rig.field<Any>("controllerHandler"))
        assertThat(ReflectionHelpers.getField<Any?>(service, "stateListener"))
            .isSameInstanceAs(rig.game)
    }

    @Test
    fun `a first frame with no service to tell goes on to the session`() {
        rig.create()
        rig.game.connectionStarted()

        rig.firstFrame()

        assertThat(rig.phase).isInstanceOf(StreamPhase.Streaming::class.java)
    }

    // How the activity binds and connects

    @Test
    fun `the service is bound with the flag that creates it`() {
        var bound: Pair<ComponentName?, Int>? = null
        val activity =
            object : Activity() {
                override fun getPackageName(): String = rig.application.packageName

                override fun bindService(
                    service: Intent,
                    conn: ServiceConnection,
                    flags: Int,
                ): Boolean {
                    bound = service.component to flags
                    return true
                }
            }
        rig.create()

        UsbDriverLink(activity, { rig.field("controllerHandler") }, rig.game).bind()

        assertThat(bound).isEqualTo(component to Context.BIND_AUTO_CREATE)
    }

    @Test
    fun `the pads are asked for before the service starts its driver`() {
        rig.create()
        val service = rig.usbDriverService()
        var startedWhenAsked: Boolean? = null
        val link =
            UsbDriverLink(
                rig.game,
                {
                    startedWhenAsked = ReflectionHelpers.getField<Boolean>(service, "started")
                    rig.field("controllerHandler")
                },
                rig.game,
            )
        rig.put("usbDriver", link)

        connection.onServiceConnected(component, service.onBind(Intent()))

        assertThat(startedWhenAsked).isFalse()
        assertThat(ReflectionHelpers.getField<Boolean>(service, "started")).isTrue()
    }

    // Once, whichever comes first

    @Test
    fun `a service that connected before the first frame is told once, at the first frame`() {
        boundService()
        rig.create()
        rig.game.connectionStarted()
        ShadowLooper.idleMainLooper()

        rig.firstFrame()
        rig.firstFrame()

        assertThat(serviceMessagesPending()).isEqualTo(1)
    }

    @Test
    fun `a service that connects after the first frame is told once, at the connection`() {
        rig.create()
        rig.game.connectionStarted()
        rig.firstFrame()
        ShadowLooper.idleMainLooper()
        val service = rig.usbDriverService()

        connection.onServiceConnected(component, service.onBind(Intent()))

        assertThat(serviceMessagesPending()).isEqualTo(1)
    }

    @Test
    fun `at the first frame the service is told before the watchdog, and the watchdog before the session`() {
        boundService()
        rig.create()
        // What had happened each time the watchdog cancelled its timeout: the service was told,
        // the session streams.
        val atCancel = mutableListOf<Pair<Boolean, Boolean>>()
        val scheduler =
            object : WatchdogScheduler {
                override fun schedule(delayMillis: Long, action: Runnable) = ScheduledTask {
                    atCancel +=
                        (serviceMessagesPending() > 0) to (rig.phase is StreamPhase.Streaming)
                }
            }
        rig.put("startupGuard", StreamStartupGuard({}, scheduler))
        rig.game.connectionStarted()
        ShadowLooper.idleMainLooper()

        rig.firstFrame()

        assertThat(atCancel).containsExactly(true to false)
        assertThat(rig.phase).isInstanceOf(StreamPhase.Streaming::class.java)
    }

    // A service that goes away

    @Test
    fun `a service that goes away is forgotten and is not told about the first frame`() {
        val service = boundService()
        rig.create()
        rig.game.connectionStarted()
        assertThat(rig.field<Boolean>("connectedToUsbDriverService")).isTrue()

        connection.onServiceDisconnected(component)
        rig.firstFrame()
        ShadowLooper.idleMainLooper()

        assertThat(rig.field<Boolean>("connectedToUsbDriverService")).isFalse()
        assertThat(rig.field<Any?>("usbDriverBinder")).isNull()
        assertThat(asksNow(service)).isFalse()
    }

    @Test
    fun `a service that went away is not unbound when the activity is destroyed`() {
        boundService()
        rig.create()
        val bound = shadowOf(rig.application).boundServiceConnections.single()
        connection.onServiceDisconnected(component)

        rig.destroyActivity()

        assertThat(shadowOf(rig.application).unboundServiceConnections).doesNotContain(bound)
    }

    @Test
    fun `a bound service is unbound once when the activity is destroyed`() {
        boundService()
        rig.create()
        val bound = shadowOf(rig.application).boundServiceConnections.single()

        rig.destroyActivity()

        assertThat(shadowOf(rig.application).unboundServiceConnections.count { it === bound })
            .isEqualTo(1)
    }

    @Test
    fun `with the setting off a stream runs and ends with the service neither bound nor unbound`() {
        // A service that could be bound: a bind would reach it.
        rig.usbDriverService()
        rig.streaming()
        val usb = connection

        rig.destroyActivity()

        assertThat(shadowOf(rig.application).boundServiceConnections).doesNotContain(usb)
        assertThat(shadowOf(rig.application).unboundServiceConnections).doesNotContain(usb)
    }

    // The permission dialog of the service

    @Test
    fun `a permission dialog that is up keeps the window from entering picture in picture`() {
        rig.preference("checkbox_enable_pip", true)
        val parameters = rig.recordPictureInPicture()
        rig.create()

        rig.game.onUsbPermissionPromptStarting()
        rig.game.connectionStarted()
        rig.game.onUsbPermissionPromptCompleted()

        // The prompt: no. Connected with the prompt up: no. The prompt closed: yes.
        assertThat(parameters.map { it.isAutoEnterEnabled })
            .containsExactly(false, false, true)
            .inOrder()
    }

    @Test
    fun `a dialog that closes without having opened leaves the count at zero`() {
        rig.preference("checkbox_enable_pip", true)
        val parameters = rig.recordPictureInPicture()
        rig.streaming()

        rig.game.onUsbPermissionPromptCompleted()

        // The window may still enter on its own, and the next dialog that opens holds it back.
        assertThat(parameters.map { it.isAutoEnterEnabled }).containsExactly(true, true).inOrder()
        rig.game.onUsbPermissionPromptStarting()
        rig.game.onUsbPermissionPromptCompleted()
        assertThat(parameters.map { it.isAutoEnterEnabled })
            .containsExactly(true, true, false, true)
            .inOrder()
    }
}
