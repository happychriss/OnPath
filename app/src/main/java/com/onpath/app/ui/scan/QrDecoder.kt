package com.onpath.app.ui.scan

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/** Reads a QR code out of one camera picture, in memory only (ZXing). One thread at a time. */
class QrDecoder {
    private val reader = QRCodeReader()

    /** The text of the QR code in the brightness plane [y] (rows of [stride] bytes), or null. */
    fun decode(y: ByteArray, stride: Int, width: Int, height: Int): String? {
        if (width <= 0 || stride < width || y.size < stride * (height - 1) + width) return null
        // the last row may come without its padding
        val plane = if (y.size >= stride * height) y else y.copyOf(stride * height)
        val source = PlanarYUVLuminanceSource(plane, stride, height, 0, 0, width, height, false)
        return try {
            reader.decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true)).text
        } catch (e: ReaderException) {
            null // expected: no readable code in this picture, the next one comes
        }
    }
}
