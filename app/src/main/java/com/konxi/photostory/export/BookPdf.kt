package com.konxi.photostory.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.konxi.photostory.data.Chapter
import com.konxi.photostory.data.Photo
import com.konxi.photostory.data.Project
import java.io.File
import java.io.FileOutputStream

/**
 * 把一本书排成 PDF：A4 竖版、白底、图片居中留白、标题与故事排在图片下方。
 *
 * 版式精神对齐 BookPage：先封面，每章一张章节页，再一张照片一页。
 * 只用 android.graphics.pdf.PdfDocument（SDK 自带），不引第三方 PDF 库。
 * 手机内存只有几百 MB：每页解码后立刻 recycle，图片按页宽采样，
 * 一张 4000px 的原图在内存里只占几 MB。
 */
object BookPdf {

    /* ---------------------------------------------------------------- 尺寸常量（pt） */

    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val MARGIN_X = 48f
    private const val TOP = 80f
    private const val BOTTOM = 190f

    private const val COLOR_INK = 0xFF1A1A1A.toInt()
    private const val COLOR_INK2 = 0xFF4A4A4A.toInt()
    private const val COLOR_INK3 = 0xFF8A8A8A.toInt()
    private const val COLOR_BOX = 0xFFE6E4E0.toInt()
    private const val COLOR_LINE = 0xFFDDDBD6.toInt()

    /** 图片解码目标长边：够 A4 打印，又不至于把手机内存吃掉 */
    private const val TARGET_LONG_SIDE = 1400

    /**
     * @param photos 已按顺序排好的、要进书的照片（调用方已按章节分好，这里只按 list 顺序排）
     * @param chapters 章节与照片的对应关系（chapterPhotoIds: chapterId -> 该章 photoId 顺序）
     * @return 生成的总页数
     */
    @Suppress("UNUSED_PARAMETER")
    fun render(
        context: Context,
        project: Project,
        chapters: List<Chapter>,
        photos: List<Photo>,
        out: File,
    ): Int {
        val document = PdfDocument()
        var pageNo: Int
        try {
            pageNo = drawCover(document, project, photos)
            pageNo = drawChapterPages(document, chapters, pageNo)
            pageNo = drawPhotoPages(document, photos, pageNo)

            out.parentFile?.let { if (!it.exists()) it.mkdirs() }
            FileOutputStream(out).use { output ->
                document.writeTo(output)
                output.flush()
            }
        } finally {
            try {
                document.close()
            } catch (e: Exception) {
                // 关不掉也不该盖住原始异常
            }
        }
        return pageNo
    }

    /* ---------------------------------------------------------------- 封面 */

    private fun drawCover(document: PdfDocument, project: Project, photos: List<Photo>): Int {
        val pageNumber = 1
        newPage(document, pageNumber) { canvas, page ->
            val w = page.info.pageWidth.toFloat()
            val h = page.info.pageHeight.toFloat()

            val title = project.name.takeIf { it.isNotBlank() } ?: "未命名项目"
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK
                textSize = 24f
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            // 项目名太长时按页宽折行，最多两行
            val lines = wrapText(title, titlePaint, w - MARGIN_X * 2, 2)
            var baseline = h * 0.40f
            for (line in lines) {
                canvas.drawText(line, w / 2f, baseline, titlePaint)
                baseline += 34f
            }

            // 一条短横线，把标题和信息分开
            val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_LINE
                strokeWidth = 0.8f
            }
            canvas.drawLine(w * 0.38f, baseline + 6f, w * 0.62f, baseline + 6f, rulePaint)

            val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK3
                textSize = 10.5f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("${photos.size} 张照片", w / 2f, baseline + 34f, metaPaint)

            val date = formatDate(project.createdAt)
            if (date.isNotBlank()) {
                canvas.drawText(date, w / 2f, baseline + 50f, metaPaint)
            }

            val note = project.note?.trim().orEmpty()
            if (note.isNotEmpty()) {
                val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = COLOR_INK2
                    textSize = 10f
                    textAlign = Paint.Align.CENTER
                }
                val noteLines = wrapText(note, notePaint, w - MARGIN_X * 2, 3)
                var y = h * 0.72f
                for (line in noteLines) {
                    canvas.drawText(line, w / 2f, y, notePaint)
                    y += 15f
                }
            }
        }
        return 1
    }

    /* ---------------------------------------------------------------- 章节页 */

    private fun drawChapterPages(document: PdfDocument, chapters: List<Chapter>, startPage: Int): Int {
        var pageNo = startPage
        for (chapter in chapters) {
            pageNo++
            val current = pageNo
            newPage(document, current) { canvas, page ->
                val w = page.info.pageWidth.toFloat()
                val h = page.info.pageHeight.toFloat()

                val kickerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = COLOR_INK3
                    textSize = 9f
                    letterSpacing = 0.12f
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText("章 节", w / 2f, h * 0.34f, kickerPaint)

                val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = COLOR_INK
                    textSize = 18f
                    typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                val title = chapter.title.takeIf { it.isNotBlank() } ?: "未命名章节"
                val titleLines = wrapText(title, titlePaint, w - MARGIN_X * 2, 2)
                var y = h * 0.40f
                for (line in titleLines) {
                    canvas.drawText(line, w / 2f, y, titlePaint)
                    y += 26f
                }

                val intro = chapter.intro.trim()
                if (intro.isNotEmpty()) {
                    val introPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = COLOR_INK2
                        textSize = 10.5f
                    }
                    val introLines = wrapText(intro, introPaint, w - MARGIN_X * 2 - 80f, 12)
                    var iy = y + 16f
                    for (line in introLines) {
                        canvas.drawText(line, MARGIN_X + 40f, iy, introPaint)
                        iy += 16f
                    }
                }
            }
        }
        return pageNo
    }

    /* ---------------------------------------------------------------- 照片页 */

    private fun drawPhotoPages(document: PdfDocument, photos: List<Photo>, startPage: Int): Int {
        var pageNo = startPage
        val total = photos.size
        for ((index, photo) in photos.withIndex()) {
            pageNo++
            val current = pageNo
            val bitmap = decodePhoto(photo)
            try {
                newPage(document, current) { canvas, page ->
                    drawPhotoPage(canvas, page.info.pageWidth.toFloat(), page.info.pageHeight.toFloat(), photo, bitmap, index + 1, total)
                }
            } finally {
                // 每页用完立刻回收：一本 60 页的书也不会同时压在内存里
                bitmap?.let { if (!it.isRecycled) it.recycle() }
            }
        }
        return pageNo
    }

    private fun drawPhotoPage(
        canvas: Canvas,
        w: Float,
        h: Float,
        photo: Photo,
        bitmap: Bitmap?,
        index: Int,
        total: Int,
    ) {
        val contentW = w - MARGIN_X * 2
        val maxImgH = h - TOP - BOTTOM
        val boxTop = TOP

        if (bitmap == null) {
            // 图片缺失：画一个灰框，绝不让这一页变成空白或者抛异常
            val frame = RectF(MARGIN_X, boxTop, MARGIN_X + contentW, boxTop + maxImgH * 0.72f)
            val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_BOX
                style = Paint.Style.FILL
            }
            canvas.drawRect(frame, boxPaint)
            val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK3
                textSize = 11f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("图片缺失", frame.centerX(), frame.centerY() + 4f, hintPaint)
        } else {
            val scale = minOf(contentW / bitmap.width.toFloat(), maxImgH / bitmap.height.toFloat())
            val drawW = (bitmap.width * scale).coerceAtLeast(1f)
            val drawH = (bitmap.height * scale).coerceAtLeast(1f)
            val left = (w - drawW) / 2f
            val top = boxTop + (maxImgH - drawH) / 2f
            val dst = RectF(left, top, left + drawW, top + drawH)
            val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
            canvas.drawBitmap(bitmap, null, dst, bitmapPaint)
        }

        val title = photo.title?.trim()?.takeIf { it.isNotEmpty() }
        val story = photo.story?.trim()?.takeIf { it.isNotEmpty() }

        var textTop = h - BOTTOM + 18f
        if (title != null) {
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK
                textSize = 16f
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            }
            for (line in wrapText(title, titlePaint, contentW, 2)) {
                canvas.drawText(line, MARGIN_X, textTop, titlePaint)
                textTop += 22f
            }
            textTop += 6f
        }
        if (story != null) {
            val storyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK2
                textSize = 10.5f
            }
            val storyLines = wrapText(story, storyPaint, contentW, 6)
            for (line in storyLines) {
                canvas.drawText(line, MARGIN_X, textTop, storyPaint)
                textTop += 16f
            }
        }

        // 右下角页码：只在有文字时贴着正文排，纯图片页压在页面右下角
        val pagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK3
            textSize = 9f
            textAlign = Paint.Align.RIGHT
        }
        val pageText = "$index / $total"
        val pageY = if (title == null && story == null) h - 44f else (textTop + 6f).coerceAtMost(h - 44f)
        canvas.drawText(pageText, w - MARGIN_X, pageY, pagePaint)
    }

    /* ---------------------------------------------------------------- 页面 / 图片 */

    private inline fun newPage(document: PdfDocument, pageNumber: Int, draw: (Canvas, PdfDocument.Page) -> Unit): Int {
        val info = PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNumber).create()
        val page = document.startPage(info)
        try {
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)
            draw(canvas, page)
        } finally {
            document.finishPage(page)
        }
        return pageNumber
    }

    /** 先 previewPath 再 originalPath；路径不存在、解码失败、OOM 都返回 null。 */
    private fun decodePhoto(photo: Photo): Bitmap? {
        val candidates = ArrayList<String>(2)
        photo.previewPath?.takeIf { it.isNotBlank() }?.let { candidates += it }
        photo.originalPath.takeIf { it.isNotBlank() }?.let { candidates += it }
        for (path in candidates) {
            val bitmap = decodeSampled(path)
            if (bitmap != null) return bitmap
        }
        return null
    }

    private fun decodeSampled(path: String): Bitmap? {
        return try {
            val file = File(path)
            if (!file.exists() || file.length() == 0L) return null

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val sample = sampleSize(bounds.outWidth, bounds.outHeight, TARGET_LONG_SIDE)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val decoded = BitmapFactory.decodeFile(path, opts) ?: return null

            // 采样后如果长边还明显大于目标，再缩一次：PDF 里的图越大越占内存
            val longest = maxOf(decoded.width, decoded.height)
            if (longest <= TARGET_LONG_SIDE * 2) return decoded
            val ratio = TARGET_LONG_SIDE.toFloat() / longest.toFloat()
            val scaledW = (decoded.width * ratio).toInt().coerceAtLeast(1)
            val scaledH = (decoded.height * ratio).toInt().coerceAtLeast(1)
            val scaled = try {
                Bitmap.createScaledBitmap(decoded, scaledW, scaledH, true)
            } catch (e: OutOfMemoryError) {
                null
            } catch (e: Exception) {
                null
            }
            if (scaled == null || scaled === decoded) return decoded
            decoded.recycle()
            scaled
        } catch (e: OutOfMemoryError) {
            null
        } catch (e: Exception) {
            null
        }
    }

    private fun sampleSize(width: Int, height: Int, target: Int): Int {
        var sample = 1
        var longest = maxOf(width, height)
        while (longest / 2 >= target && sample < 16) {
            longest /= 2
            sample *= 2
        }
        return sample
    }

    /* ---------------------------------------------------------------- 折行 */

    /**
     * 按字符宽度折行（中文没有空格，不能靠 breakText 的英文逻辑偷懒）。
     * \n 强制换行；超过 maxLines 时给最后一行加「…」。
     */
    private fun wrapText(text: String, paint: Paint, maxWidth: Float, maxLines: Int): List<String> {
        if (text.isEmpty() || maxWidth <= 0f) return emptyList()
        val out = ArrayList<String>(maxLines.coerceAtLeast(1) + 1)
        val paragraphs = text.split('\n')
        var truncated = false

        for (paragraph in paragraphs) {
            if (out.size >= maxLines) {
                truncated = true
                break
            }
            if (paragraph.isEmpty()) {
                out += ""
                continue
            }
            var start = 0
            while (start < paragraph.length) {
                if (out.size >= maxLines) {
                    truncated = true
                    break
                }
                var end = start
                var lastFit = start
                while (end < paragraph.length) {
                    val next = paragraph.codePointAt(end).let { if (Character.isSupplementaryCodePoint(it)) 2 else 1 }
                    val candidate = paragraph.substring(start, minOf(end + next, paragraph.length))
                    if (paint.measureText(candidate) <= maxWidth) {
                        end += next
                        lastFit = end
                    } else {
                        break
                    }
                }
                if (lastFit == start) {
                    // 单个字符就超出宽度：硬塞一个字符，避免死循环
                    lastFit = start + 1
                }
                out += paragraph.substring(start, lastFit).trimEnd()
                start = lastFit
            }
        }

        if (truncated && out.isNotEmpty()) {
            val last = out.lastIndex
            var line = out[last]
            while (line.isNotEmpty() && paint.measureText("$line…") > maxWidth) {
                line = line.substring(0, line.length - 1)
            }
            out[last] = "$line…"
        }
        return out
    }

    private fun formatDate(millis: Long): String {
        if (millis <= 0L) return ""
        return try {
            java.text.SimpleDateFormat("yyyy 年 M 月 d 日", java.util.Locale.CHINA).format(java.util.Date(millis))
        } catch (e: Exception) {
            ""
        }
    }
}
