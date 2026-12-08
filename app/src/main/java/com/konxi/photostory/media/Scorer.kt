package com.konxi.photostory.media

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 本地评分：从像素统计推导评分，不联网、不调 AI。
 *
 * 移植自 web 版 score/metrics.ts + localScore.ts，算法一字未改 —— 同一张照片
 * 在电脑版和手机版打分必须一致，否则用户会觉得「换了个软件就不认识了」。
 *
 * 为什么不用大模型：IQA-PyTorch 那类工具箱是 Python + 几百 MB 权重，
 * 塞不进 APK；而「曝光/清晰度/色彩」这三件事本来就该用像素说话。
 */
object Scorer {

    data class Metrics(
        val exposure: Double,
        val sharpness: Double,
        val color: Double,
        val scene: String,
        val meanLuma: Double,
        val contrast: Double,
        val clippedHigh: Double,
        val clippedLow: Double,
        val saturation: Double,
        val edgeEnergy: Double,
        val p05: Double,
        val p50: Double,
        val p95: Double,
    )

    data class Breakdown(
        val composition: Double,
        val lighting: Double,
        val color: Double,
        val subject: Double,
        val timing: Double,
        val technique: Double,
    )

    data class Result(val overall: Double, val breakdown: Breakdown, val advice: List<String>)

    private const val SAMPLE_W = 220

    private fun clamp(n: Double, min: Double = 0.0, max: Double = 100.0): Double =
        min(max, max(min, n))

    private fun round1(n: Double): Double = (n * 10).roundToInt() / 10.0

    fun measure(bitmap: Bitmap): Metrics? {
        val sw = bitmap.width
        val sh = bitmap.height
        if (sw <= 0 || sh <= 0) return null

        val w = SAMPLE_W
        val h = max(1, (sh.toDouble() / sw * w).roundToInt())
        val scaled = Bitmap.createScaledBitmap(bitmap, w, h, true)
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)
        if (scaled !== bitmap) scaled.recycle()

        val count = w * h
        val luma = FloatArray(count)
        val sat = FloatArray(count)
        var sum = 0.0
        var clippedHigh = 0
        var clippedLow = 0
        var satSum = 0.0

        for (p in 0 until count) {
            val c = pixels[p]
            val r = ((c shr 16) and 0xFF) / 255.0
            val g = ((c shr 8) and 0xFF) / 255.0
            val b = (c and 0xFF) / 255.0
            val y = 0.2126 * r + 0.7152 * g + 0.0722 * b
            luma[p] = y.toFloat()
            sum += y
            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            val s = if (mx == 0.0) 0.0 else (mx - mn) / mx
            sat[p] = s.toFloat()
            satSum += s
            if (y >= 0.98) clippedHigh++
            if (y <= 0.02) clippedLow++
        }

        val mean = sum / count
        var variance = 0.0
        for (p in 0 until count) {
            val d = luma[p] - mean
            variance += d * d
        }
        val contrast = sqrt(variance / count)

        var edge = 0.0
        var edgeCount = 0
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                val v = 4 * luma[i] - luma[i - 1] - luma[i + 1] - luma[i - w] - luma[i + w]
                edge += abs(v).toDouble()
                edgeCount++
            }
        }
        val edgeEnergy = if (edgeCount > 0) edge / edgeCount else 0.0
        val saturation = satSum / count
        val highRatio = clippedHigh.toDouble() / count
        val lowRatio = clippedLow.toDouble() / count

        val sorted = luma.clone()
        sorted.sort()
        fun at(q: Double): Double =
            sorted[min(count - 1, max(0, (q * (count - 1)).roundToInt()))].toDouble()
        val p05 = at(0.05)
        val p50 = at(0.5)
        val p95 = at(0.95)

        val scene = when {
            p50 < 0.22 && p95 >= 0.3 -> "lowkey"
            p50 > 0.78 -> "highkey"
            else -> "normal"
        }

        val exposure = exposureFor(scene, p05, p50, p95, highRatio, lowRatio)
        val sharpness = clamp(
            34 + log10(max(edgeEnergy, 1e-4) / 0.008) * 26 + min(contrast, 0.32) * 90,
            5.0,
            100.0,
        )
        val satScore = when {
            saturation < 0.18 -> 100 - (0.18 - saturation) * 320
            saturation > 0.42 -> 100 - (saturation - 0.42) * 210
            else -> 96.0
        }
        val color = clamp(satScore * 0.8 + min(contrast, 0.3) * 60, 5.0, 100.0)

        return Metrics(
            exposure = round1(exposure),
            sharpness = round1(sharpness),
            color = round1(color),
            scene = scene,
            meanLuma = mean,
            contrast = contrast,
            clippedHigh = highRatio,
            clippedLow = lowRatio,
            saturation = saturation,
            edgeEnergy = edgeEnergy,
            p05 = p05,
            p50 = p50,
            p95 = p95,
        )
    }

    fun score(bitmap: Bitmap): Result? {
        val m = measure(bitmap) ?: return null

        val composition = clamp(62 + (m.contrast - 45) * 0.55 + (m.exposure - 70) * 0.18)
        val lighting = clamp(m.exposure * 0.82 + m.contrast * 0.28)
        val colorScore = clamp(m.color)
        val subject = clamp(58 + m.sharpness * 0.32 + (m.edgeEnergy - 18) * 0.35)
        val timing = clamp(60 + m.sharpness * 0.22 + (m.contrast - 45) * 0.3)
        val technique = clamp(m.sharpness * 0.62 + m.color * 0.18 + m.exposure * 0.2)

        val breakdown = Breakdown(
            composition = round1(composition),
            lighting = round1(lighting),
            color = round1(colorScore),
            subject = round1(subject),
            timing = round1(timing),
            technique = round1(technique),
        )
        val overall = round1(
            breakdown.composition * 0.25 +
                breakdown.lighting * 0.2 +
                breakdown.color * 0.15 +
                breakdown.subject * 0.2 +
                breakdown.timing * 0.1 +
                breakdown.technique * 0.1,
        )

        val advice = ArrayList<String>()
        if (m.clippedHigh > 0.06) advice += "高光有溢出，后期压一下亮部"
        if (m.clippedLow > 0.08) advice += "暗部死黑偏多，提一点阴影"
        if (m.sharpness < 55) advice += "清晰度偏低，注意对焦或快门速度"
        if (m.contrast < 30) advice += "画面偏灰，可适当加对比"
        if (m.saturation < 18) advice += "色彩偏淡，可轻微加饱和"
        if (advice.isEmpty()) advice += "画质与曝光没有硬伤，可以进入文字打磨"

        return Result(overall, breakdown, advice)
    }

    private fun exposureFor(
        scene: String,
        p05: Double,
        p50: Double,
        p95: Double,
        highRatio: Double,
        lowRatio: Double,
    ): Double {
        if (scene == "lowkey") {
            val highlight = clamp((p95 - 0.28) * 135)
            val range = clamp((p95 - p05) * 170)
            val shadow = clamp(100 - max(0.0, lowRatio - 0.55) * 160)
            val score = highlight * 0.42 + range * 0.3 + shadow * 0.28 -
                max(0.0, highRatio - 0.06) * 90
            return clamp(score, 5.0, 94.0)
        }
        if (scene == "highkey") {
            val base = 100 - abs(p50 - 0.8) * 120
            val shadow = clamp(100 - max(0.0, lowRatio - 0.06) * 200)
            val range = clamp((p95 - p05) * 120)
            return clamp(
                base * 0.7 + shadow * 0.2 + range * 0.1 - max(0.0, highRatio - 0.12) * 80,
                5.0,
                100.0,
            )
        }
        val base = 100 - abs(p50 - 0.46) * 130
        return clamp(
            base - max(0.0, highRatio - 0.02) * 150 - max(0.0, lowRatio - 0.08) * 90,
            5.0,
            100.0,
        )
    }
}
