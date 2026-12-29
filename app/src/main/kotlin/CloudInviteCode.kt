package io.github.fpqc.doxa

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.ResultMetadataType
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.BarcodeFormat
import java.io.Closeable
import java.nio.ByteBuffer

/** A single in-memory symbol, including the standard four-module quiet zone. */
internal class CloudInviteCode private constructor(private val modules: BitMatrix) : Closeable {
    val size get() = modules.width
    operator fun get(x: Int, y: Int): Boolean = modules[x, y]
    override fun close() = modules.clear()

    companion object {
        // Same envelope as OwnerTicket. Only the ticket parser can validate its
        // canonical fields and temporary key. Generic QR text never opens a URI.
        private fun isFrame(bytes: ByteArray): Boolean {
            if (bytes.size !in 6..2564) return false
            val header = ByteBuffer.wrap(bytes).int
            return header in 1..2048 && bytes.size - 4 - header in 1..512
        }

        fun encode(frame: ByteArray): CloudInviteCode {
            require(isFrame(frame))
            // ZXing takes a String. Its default byte mode is ISO-8859-1, a
            // lossless 1:1 mapping which leaves the binary wire frame intact.
            val level = if (frame.size <= 2331) ErrorCorrectionLevel.M else ErrorCorrectionLevel.L
            return CloudInviteCode(QRCodeWriter().encode(
                String(frame, Charsets.ISO_8859_1), BarcodeFormat.QR_CODE, 0, 0,
                mapOf(EncodeHintType.ERROR_CORRECTION to level)
            ))
        }

        /** Transfer exactly one QR byte segment. The recipient owns the result. */
        fun scan(luminance: ByteArray, side: Int): ByteArray? {
            require(side in 1..2048 && luminance.size == side * side)
            val source = PlanarYUVLuminanceSource(luminance, side, side, 0, 0, side, side, false)
            val image = BinaryBitmap(HybridBinarizer(source))
            val hints = mapOf(DecodeHintType.CHARACTER_SET to Charsets.ISO_8859_1.name())
            val result = try {
                val reader = QRCodeReader()
                try {
                    reader.decode(image, hints)
                } catch (_: ReaderException) {
                    // Dense symbols can fool finder-pattern detection in one scan order.
                    // Retry once from the opposite corner, reusing the binary image.
                    image.blackMatrix.rotate180()
                    reader.decode(image, hints)
                }
            } catch (_: ReaderException) {
                return null
            }
            val metadata = result.resultMetadata
            val segments = metadata?.get(ResultMetadataType.BYTE_SEGMENTS) as? List<*>
            try {
                val frame = segments?.singleOrNull() as? ByteArray ?: return null
                if (metadata?.containsKey(ResultMetadataType.STRUCTURED_APPEND_SEQUENCE) == true ||
                    result.text.length != frame.size || !isFrame(frame)) return null
                return frame.copyOf()
            } finally {
                result.rawBytes?.fill(0)
                segments?.forEach { (it as? ByteArray)?.fill(0) }
            }
        }
    }
}
