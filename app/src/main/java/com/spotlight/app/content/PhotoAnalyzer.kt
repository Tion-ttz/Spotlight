package com.spotlight.app.content

import android.graphics.Bitmap
import android.graphics.Color
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.io.Closeable

/** 每批图片共用两个本地识别器。任一模型不可用时，仍保留颜色、日期、文件名等索引。 */
internal class PhotoAnalyzer : Closeable {
    private val ocr = lazy { TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()) }
    private val labeler = lazy {
        ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.58f).build())
    }

    suspend fun recognizeText(bitmap: Bitmap): String? = safely {
        ocr.value.process(InputImage.fromBitmap(bitmap, 0)).await().text.trim()
    }

    suspend fun analyze(bitmap: Bitmap, name: String): PictureFeatures {
        val image = InputImage.fromBitmap(bitmap, 0)
        val text = recognizeText(bitmap)?.take(8192)
        val classifications = safely {
            labeler.value.process(image).await().sortedByDescending { it.confidence }.take(8).map { it.text }
        }
        val (colors, signature) = colorsAndSignature(bitmap)
        val tags = linkedSetOf<String>()
        if (screenshot.containsMatchIn(name)) tags.add("截图")
        classifications.orEmpty().forEach { label -> tags += localizedLabels(label) }
        tags += colors
        if (bitmap.width > bitmap.height) tags.add("横屏")
        else if (bitmap.width < bitmap.height) tags.add("竖屏")
        else tags.add("方形")
        if (!text.isNullOrBlank()) {
            tags.add("文字")
            if (invoice.containsMatchIn(text)) tags.add("票据")
            if (courier.containsMatchIn(text)) tags.add("快递")
        }
        return PictureFeatures(text.orEmpty(), tags.toList(), signature, text == null || classifications == null)
    }

    private suspend fun <T> safely(operation: suspend () -> T): T? = try {
        operation()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    } catch (_: LinkageError) {
        // 个别 ROM 无法加载本地识别引擎。
        null
    }

    override fun close() {
        if (ocr.isInitialized()) ocr.value.close()
        if (labeler.isInitialized()) labeler.value.close()
    }

    companion object {
        private val screenshot = Regex("screenshot|screen.shot|截屏|截图|屏幕快照", RegexOption.IGNORE_CASE)
        private val invoice = Regex("发票|合计金额|价税合计|收款人|收据|票号")
        private val courier = Regex("运单号|取件码|快递|驿站")
    }
}

/** 均匀采样 32 × 32 个像素，计算主色和分区均值。透明背景按白色处理。 */
internal fun colorsAndSignature(bitmap: Bitmap): Pair<List<String>, ByteArray> {
    val sums = IntArray(48)
    val histogram = mutableMapOf<String, Int>()
    val hsv = FloatArray(3)
    for (y in 0 until 32) {
        for (x in 0 until 32) {
            val pixel = bitmap.getPixel((2 * x + 1) * bitmap.width / 64, (2 * y + 1) * bitmap.height / 64)
            val color = if (Color.alpha(pixel) < 128) Color.WHITE else pixel
            val offset = ((y / 8) * 4 + x / 8) * 3
            sums[offset] += Color.red(color)
            sums[offset + 1] += Color.green(color)
            sums[offset + 2] += Color.blue(color)
            Color.colorToHSV(color, hsv)
            val (h, s, v) = hsv
            val label = when {
                v < 0.19f -> "黑色"
                s < 0.13f -> if (v > 0.87f) "白色" else "灰色"
                h >= 330f && v >= 0.82f && s < 0.6f -> "粉色"
                h < 14f || h >= 346f -> "红色"
                h < 45f && v < 0.65f -> "棕色"
                h < 44f -> "橙色"
                h < 70f -> "黄色"
                h < 163f -> "绿色"
                h < 192f -> "青色"
                h < 260f -> "蓝色"
                h < 313f -> "紫色"
                else -> "粉色"
            }
            histogram[label] = (histogram[label] ?: 0) + 1
        }
    }
    val colors = histogram.entries.sortedByDescending { it.value }.take(3)
        .filterIndexed { index, entry -> index == 0 || entry.value >= 145 }.map { it.key }
    return colors to ByteArray(48) { (sums[it] / 64).toByte() }
}
