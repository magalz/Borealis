package com.limelight.utils

import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.NvApp

internal object AppShortcutIds {
    fun getShortcutIdForGame(computer: ComputerDetails, app: NvApp): String =
        "${computer.uuid}${app.appId}"

    // The id of an app shortcut is the host id and the app id with no separator between them (see
    // getShortcutIdForGame), so a host id that another one starts with must not match by prefix.
    // An id that is the host id followed by ASCII digits, with one minus sign before them, is read
    // as one of its apps: the host builds the app id as abs((int32_t) crc32), and abs(INT32_MIN)
    // stays negative. A minus sign alone is not an app id.
    fun isShortcutOfHost(shortcutId: String, hostId: String): Boolean {
        if (!shortcutId.startsWith(hostId)) return false
        val rest = shortcutId.drop(hostId.length)
        val digits = rest.removePrefix("-")
        return rest.isEmpty() || (digits.isNotEmpty() && digits.all { it in '0'..'9' })
    }
}
