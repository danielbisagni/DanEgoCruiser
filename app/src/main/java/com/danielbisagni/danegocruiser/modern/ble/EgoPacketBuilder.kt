package com.danielbisagni.danegocruiser.modern.ble

object EgoPacketBuilder {

    /**
     * Draft packet builder based on the old APK structure.
     * This builds a 20-byte frame:
     * [0]=0xBB, [1]=0xBB, [2]=0x14 (20 bytes), [19]=checksum(sum of 0..18)
     *
     * You will likely tune bytes 4/5 and 12..15 after testing.
     */
    fun buildTestPacket(
        controlValue: Int = 0,
        flagA: Int = 0,
        flagB: Int = 0
    ): ByteArray {
        val data = ByteArray(20)

        data[0] = 0xBB.toByte()
        data[1] = 0xBB.toByte()
        data[2] = 20.toByte()
        data[3] = 0x00

        // control value
        data[4] = ((controlValue shr 8) and 0xFF).toByte()
        data[5] = (controlValue and 0xFF).toByte()

        // reserved bytes
        for (i in 6..11) {
            data[i] = 0x00
        }

        // flags / toggles
        data[12] = ((flagA shr 8) and 0xFF).toByte()
        data[13] = (flagA and 0xFF).toByte()
        data[14] = ((flagB shr 8) and 0xFF).toByte()
        data[15] = (flagB and 0xFF).toByte()

        // reserved bytes
        data[16] = 0x00
        data[17] = 0x00
        data[18] = 0x00

        // checksum = sum of bytes 0..18
        var sum = 0
        for (i in 0..18) {
            sum = (sum + (data[i].toInt() and 0xFF)) and 0xFF
        }
        data[19] = sum.toByte()

        return data
    }

    fun toHex(data: ByteArray): String {
        return data.joinToString(" ") { "%02X".format(it) }
    }
}