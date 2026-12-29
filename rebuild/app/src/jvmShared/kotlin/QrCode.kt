package yuedu.app

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

@Composable
fun QrCode(text: String, modifier: Modifier = Modifier, dark: Color = Color.Black, light: Color = Color.White) {
    val matrix = remember(text) {
        runCatching {
            QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(
                EncodeHintType.MARGIN to 1,
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M
            ))
        }.getOrNull()
    }
    Canvas(modifier) {
        drawRect(light)
        val m = matrix ?: return@Canvas
        val n = m.width
        val cell = minOf(size.width, size.height) / n
        val ox = (size.width - cell * n) / 2f
        val oy = (size.height - cell * n) / 2f
        val pad = 0.5f
        for (y in 0 until n) for (x in 0 until n) {
            if (m.get(x, y)) drawRect(dark, Offset(ox + x * cell, oy + y * cell), Size(cell + pad, cell + pad))
        }
    }
}
