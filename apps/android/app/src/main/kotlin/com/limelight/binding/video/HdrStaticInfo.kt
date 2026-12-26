package com.limelight.binding.video

import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val HDR_STATIC_INFO_SIZE = 25

/** The HDR static info that a codec takes, from the metadata of the host. */
internal fun hdrStaticInfo(metadata: ByteArray): ByteBuffer {
    val hdrStaticInfo = ByteBuffer.allocate(HDR_STATIC_INFO_SIZE).order(ByteOrder.LITTLE_ENDIAN)
    val hdrMetadata = ByteBuffer.wrap(metadata).order(ByteOrder.LITTLE_ENDIAN)

    // Create a HDMI Dynamic Range and Mastering InfoFrame as defined by CTA-861.3
    hdrStaticInfo.put(0.toByte()) // Metadata type
    hdrStaticInfo.putShort(hdrMetadata.getShort()) // RX
    hdrStaticInfo.putShort(hdrMetadata.getShort()) // RY
    hdrStaticInfo.putShort(hdrMetadata.getShort()) // GX
    hdrStaticInfo.putShort(hdrMetadata.getShort()) // GY
    hdrStaticInfo.putShort(hdrMetadata.getShort()) // BX
    hdrStaticInfo.putShort(hdrMetadata.getShort()) // BY
    hdrStaticInfo.putShort(hdrMetadata.getShort()) // White X
    hdrStaticInfo.putShort(hdrMetadata.getShort()) // White Y
    hdrStaticInfo.putShort(hdrMetadata.getShort()) // Max mastering luminance
    hdrStaticInfo.putShort(hdrMetadata.getShort()) // Min mastering luminance
    hdrStaticInfo.putShort(hdrMetadata.getShort()) // Max content luminance
    hdrStaticInfo.putShort(hdrMetadata.getShort()) // Max frame average luminance

    hdrStaticInfo.rewind()
    return hdrStaticInfo
}
