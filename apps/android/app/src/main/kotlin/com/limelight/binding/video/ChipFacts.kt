package com.limelight.binding.video

import com.limelight.LimeLog
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogTag
import java.io.BufferedReader
import java.io.File
import java.io.FileReader
import java.io.IOException
import java.util.Locale
import java.util.regex.Pattern

/** What the GL renderer name and the `/proc` and `/sys` files say about the chip. */
internal object ChipFacts {
    private const val ADRENO_GLES_31_FIRST_MODEL = 400
    private const val ADRENO_MODEL_DIGITS = 3

    fun isPowerVR(glRenderer: String): Boolean {
        return glRenderer.lowercase(Locale.getDefault()).contains("powervr")
    }

    private fun getAdrenoVersionString(glRenderer: String): String? {
        // The Java trim() removes every character up to the space, not only whitespace, so the
        // lambda stays: it keeps the behaviour of the inherited Java.
        val renderer = glRenderer.lowercase(Locale.getDefault()).trim { it <= ' ' }

        if (!renderer.contains("adreno")) {
            return null
        }

        // The model number is the number that follows "adreno", at least three digits and at most
        // nine, so that it fits an Int.
        val modelNumberPattern = Pattern.compile("adreno[^0-9]*([0-9]{3,9})(?![0-9])")

        val matcher = modelNumberPattern.matcher(renderer)
        if (!matcher.find()) {
            return null
        }

        val modelNumber: String? = matcher.group(1)
        LimeLog.info("Found Adreno GPU: $modelNumber")
        return modelNumber
    }

    fun isLowEndSnapdragonRenderer(glRenderer: String): Boolean {
        val modelNumber = getAdrenoVersionString(glRenderer)
        if (modelNumber == null) {
            // Not an Adreno GPU
            return false
        }

        // The current logic is to identify low-end SoCs based on a zero in the x0x place of the
        // three-digit models; a longer model number is a newer generation.
        return modelNumber.length == ADRENO_MODEL_DIGITS && modelNumber[1] == '0'
    }

    fun getAdrenoRendererModelNumber(glRenderer: String): Int {
        val modelNumber = getAdrenoVersionString(glRenderer)
        if (modelNumber == null) {
            // Not an Adreno GPU
            return -1
        }

        return Integer.parseInt(modelNumber)
    }

    // This is a workaround for some broken devices that report
    // only GLES 3.0 even though the GPU is an Adreno 4xx series part.
    // An example of such a device is the Huawei Honor 5x with the
    // Snapdragon 616 SoC (Adreno 405).
    fun isGLES31SnapdragonRenderer(glRenderer: String): Boolean {
        // Snapdragon 4xx and higher support GLES 3.1
        return getAdrenoRendererModelNumber(glRenderer) >= ADRENO_GLES_31_FIRST_MODEL
    }

    private fun readCpuinfo(): String {
        val cpuInfo = StringBuilder()
        return BufferedReader(FileReader(File("/proc/cpuinfo"))).use { br ->
            while (true) {
                val ch = br.read()
                if (ch == -1) break
                cpuInfo.append(ch.toChar())
            }

            cpuInfo.toString()
        }
    }

    private fun stringContainsIgnoreCase(string: String, substring: String): Boolean {
        return string.lowercase(Locale.ENGLISH).contains(substring.lowercase(Locale.ENGLISH))
    }

    // Kept (BORE-180): each probe returns on a hit.
    @Suppress("ReturnCount")
    fun isExynos4Device(): Boolean {
        try {
            // Try reading CPU info too look for
            val cpuInfo = readCpuinfo()

            // SMDK4xxx is Exynos 4
            if (stringContainsIgnoreCase(cpuInfo, "SMDK4")) {
                LimeLog.info("Found SMDK4 in /proc/cpuinfo")
                return true
            }

            // If we see "Exynos 4" also we'll count it
            if (stringContainsIgnoreCase(cpuInfo, "Exynos 4")) {
                LimeLog.info("Found Exynos 4 in /proc/cpuinfo")
                return true
            }
        } catch (e: IOException) {
            BorealisLog.w(LogTag.VIDEO, "Could not read /proc/cpuinfo to detect Exynos 4", e)
        }

        try {
            val systemDir = File("/sys/devices/system")
            val files = systemDir.listFiles()
            if (files != null) {
                for (f in files) {
                    if (stringContainsIgnoreCase(f.name, "exynos4")) {
                        LimeLog.info("Found exynos4 in /sys/devices/system")
                        return true
                    }
                }
            }
        } catch (e: SecurityException) {
            BorealisLog.w(LogTag.VIDEO, "Could not list /sys/devices/system to detect Exynos 4", e)
        }

        return false
    }
}
