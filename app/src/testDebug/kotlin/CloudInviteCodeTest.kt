package io.github.fpqc.doxa

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class CloudInviteCodeTest {
    private fun frame(header: Int, key: Int): ByteArray =
        ByteBuffer.allocate(4 + header + key).putInt(header)
            .put(ByteArray(header + key) { it.toByte() }).array()

    @Test fun singleSymbolRoundTripsOpaqueBytesAtBothErrorCorrectionLevels() {
        for ((header, key) in listOf(560 to 228, 1815 to 512, 1816 to 512, 2048 to 512)) {
            val wire = frame(header, key)
            val symbol = CloudInviteCode.encode(wire)
            val side = symbol.size * 5
            val gray = ByteArray(side * side) { index ->
                if (symbol[(index % side) / 5, (index / side) / 5]) 0 else -1
            }
            symbol.close()
            for (x in 0 until symbol.size) for (y in 0 until symbol.size) assertFalse(symbol[x, y])
            assertArrayEquals(wire, CloudInviteCode.scan(gray, side))
            val rotated = ByteArray(gray.size) { i -> gray[(side - 1 - i % side) * side + i / side] }
            assertArrayEquals(wire, CloudInviteCode.scan(rotated, side))
        }
    }

    @Test fun ignoresUnrelatedUrlsAndUnusableCameraFrames() {
        val side = 640
        val url = QRCodeWriter().encode("https://example.org", BarcodeFormat.QR_CODE, side, side)
        val pixels = ByteArray(side * side) { if (url[it % side, it / side]) 0 else -1 }
        assertNull(CloudInviteCode.scan(pixels, side))
        pixels.fill(0)
        assertNull(CloudInviteCode.scan(pixels, side))
        assertThrows(IllegalArgumentException::class.java) { CloudInviteCode.scan(pixels, 2049) }
    }

    @Test fun rejectsBadLengthsBeforeRendering() {
        for (invalid in listOf(frame(0, 10), frame(10, 0), frame(2049, 20), frame(80, 513))) {
            assertThrows(IllegalArgumentException::class.java) { CloudInviteCode.encode(invalid) }
        }
    }
}
