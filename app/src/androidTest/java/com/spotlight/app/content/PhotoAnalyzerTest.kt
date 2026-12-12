package com.spotlight.app.content

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class PhotoAnalyzerTest {
    @Test fun previewDecodesAndDownsamplesTheImage() {
        val source = Bitmap.createBitmap(1920, 900, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.BLUE)
        val output = ByteArrayOutputStream()
        source.compress(Bitmap.CompressFormat.PNG, 100, output)
        source.recycle()
        val bytes = output.toByteArray()
        val loaded = decodeImage(320) { bytes.inputStream() }
        assertTrue(loaded.bitmap.width in 1..320)
        assertTrue("蓝色" in colorsAndSignature(loaded.bitmap).first)
        loaded.bitmap.recycle()
    }

    @Test fun bundledModelsRecognizeTextWithoutDownloadingOrSelectingPrivatePhotos() = runBlocking {
        val bitmap = Bitmap.createBitmap(680, 320, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 76f }
            drawText("Spotlight 2026", 48f, 136f, paint)
            drawText("上海  取件码", 48f, 252f, paint)
        }
        val result = PhotoAnalyzer().use { it.analyze(bitmap, "Screenshot.png") }
        assertTrue(result.tags.contains("白色"))
        assertTrue(result.tags.contains("截图"))
        assertTrue(result.recognizedText, result.recognizedText.contains("2026"))
        assertTrue(result.recognizedText, searchable(result.recognizedText).contains("上海"))
        assertFalse("至少一个模型没有完成", result.partial)
        bitmap.recycle()
    }
}
