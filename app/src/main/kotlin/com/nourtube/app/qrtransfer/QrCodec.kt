package com.nourtube.app.qrtransfer

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * QR encode/decode for the optical transfer, on **ZXing**.
 *
 * ZXing rather than ML Kit deliberately: ML Kit's barcode scanner needs Google Play Services in its
 * usual form, and this app is sideloaded onto a Huawei where Play Services is often absent. ZXing is
 * pure Java, does both directions, and adds no Google dependency.
 *
 * Frames are carried as **ISO-8859-1 text**, which is the trick that lets arbitrary bytes ride
 * inside a QR code: that charset maps bytes 0..255 one-to-one onto characters, so the round trip is
 * lossless. Encoding the same bytes as UTF-8 would mangle anything above 0x7F.
 */
object QrCodec {

    /** The one charset that survives a byte round-trip through ZXing's string-based API. */
    private val BYTE_CHARSET = Charsets.ISO_8859_1

    /**
     * **RGB_565, not ARGB_8888** — half the memory for output that is pure black and white.
     *
     * A QR code has two colours and no transparency, so the extra byte per pixel of ARGB_8888 buys
     * nothing here. It costs, though, in the two places this is used: the sender re-renders a frame
     * roughly ten times a second during an optical transfer (ARGB_8888 at 720px is ~2 MB allocated
     * and thrown away per frame, which is real GC pressure at exactly the moment the camera needs
     * the CPU), and the install screen holds two full-size codes on screen at once. PNG compression
     * of the shared image is unaffected.
     */
    private val QR_BITMAP_CONFIG = Bitmap.Config.RGB_565

    /**
     * Renders [frame] as a QR bitmap [size] px square.
     *
     * **Error correction is deliberately the LOWEST (L).** Higher levels spend modules on redundancy
     * the fountain layer already provides far more cheaply — a frame this camera misses is simply
     * replaced by the next one, so paying ~25% of every frame's capacity to rescue a damaged one is
     * a bad trade. L maximises payload per frame, which is what throughput actually depends on.
     */
    fun encodeToBitmap(frame: ByteArray, size: Int): Bitmap? = runCatching {
        val text = String(frame, BYTE_CHARSET)
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L,
            EncodeHintType.CHARACTER_SET to BYTE_CHARSET.name(),
            // No quiet zone from ZXing: the composable draws the code on a white card that already
            // provides the margin, and a doubled margin just shrinks the modules.
            EncodeHintType.MARGIN to 1,
        )
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
        val width = matrix.width
        val height = matrix.height
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                pixels[row + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
            }
        }
        Bitmap.createBitmap(width, height, QR_BITMAP_CONFIG).apply {
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }.getOrNull()

    /**
     * Renders [text] (a URL) as a QR bitmap [size] px square, for a code that gets **kept** —
     * screenshotted, sent on WhatsApp, printed, photographed off someone else's screen.
     *
     * Deliberately the opposite trade-off from [encodeToBitmap]. There, error correction is the
     * lowest possible because a missed frame costs nothing — another one arrives 100ms later. Here
     * there is no next frame: one code, read once, by an unknown camera, possibly from a photo of a
     * photo. **Level Q (~25% recoverable)** buys that robustness, and the payload is a short URL, so
     * the capacity it costs is capacity this code was never going to use. The wider margin is the
     * quiet zone the spec requires for scanners that aren't looking for a code in a known place.
     */
    fun encodeTextToBitmap(text: String, size: Int): Bitmap? = runCatching {
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.Q,
            EncodeHintType.CHARACTER_SET to Charsets.UTF_8.name(),
            EncodeHintType.MARGIN to 2,
        )
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
        val width = matrix.width
        val height = matrix.height
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                pixels[row + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
            }
        }
        Bitmap.createBitmap(width, height, QR_BITMAP_CONFIG).apply {
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }.getOrNull()

    /**
     * Decodes one camera frame's luminance plane, returning the raw bytes or null.
     *
     * Takes the Y plane directly from CameraX's YUV_420_888 output — no bitmap conversion, no
     * colour work. At 30 frames a second on the main capture path, allocating and converting a
     * bitmap per frame is the difference between a usable scanner and a stuttering one.
     */
    fun decodeLuminance(
        data: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int = width,
    ): ByteArray? = runCatching {
        val source = PlanarYUVLuminanceSource(
            data, rowStride, height, 0, 0, minOf(width, rowStride), height, false,
        )
        val hints = mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            // The sender emits a new code every frame, so there is no value in ZXing spending extra
            // time hunting a harder read — a miss costs nothing, the next frame is already coming.
            DecodeHintType.TRY_HARDER to false,
            DecodeHintType.CHARACTER_SET to BYTE_CHARSET.name(),
        )
        val result = MultiFormatReader().apply { setHints(hints) }
            .decodeWithState(BinaryBitmap(HybridBinarizer(source)))
        result.text.toByteArray(BYTE_CHARSET)
    }.getOrNull()
}
