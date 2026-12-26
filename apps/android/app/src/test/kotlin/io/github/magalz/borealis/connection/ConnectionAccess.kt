package io.github.magalz.borealis.connection

import com.limelight.nvstream.NvConnection
import org.robolectric.util.ReflectionHelpers

/**
 * Calls the function [name] of the connection type detection, which the connection has or, when it
 * has a field `connectionType`, the object in it. It fails when none, or more than one, has the
 * name.
 */
internal fun <T> NvConnection.callDetection(name: String): T {
    val part =
        NvConnection::class
            .java
            .declaredFields
            .singleOrNull { it.name == "connectionType" }
            ?.apply { isAccessible = true }
            ?.get(this)
    val owner =
        listOfNotNull(this, part).single { owner ->
            owner.javaClass.declaredMethods.any { it.name == name }
        }
    return ReflectionHelpers.callInstanceMethod(owner, name)
}
