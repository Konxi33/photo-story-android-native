package com.konxi.photostory.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

/**
 * 图片仓：导入、缩略图、EXIF。
 *
 * 全部用系统自带的 BitmapFactory / ExifInterface，不碰 WebView，也不依赖任何
 * 第三方图片库（Glide 之类）。理由：老机器上少一个依赖就少一份崩溃面，
 * 而且我们只需要「读一张、缩到预览尺寸、缓存成文件」三件事。
 */
class ImageStore(private val context: Context) {

    /** 原图与预览图都放在应用私有目录：卸载即清干净，不需要存储权限 */
    val originalDir: File by lazy { File(context.filesDir, "assets/original").apply { mkdirs() } }
    val previewDir: File by lazy { File(context.filesDir, "assets/preview").apply { mkdirs() } }

    data class Imported(
        val originalPath: String,
        val previewPath: String?,
        val width: Int,
        val height: Int,
        val takenAt: Long?,
        val fileName: String,
    )

    /**
     * 把系统相册给的一条 URI 落成应用内文件。
     * 之前踩过的坑：某些 OPPO/小米 ROM 给的 content:// 在一次媒体扫描后就失效，
     * 所以进来就复制，绝不长期持有外部 URI。
     */
    fun import(uri: Uri, photoId: String): Imported? {
        val original = File(originalDir, "$photoId.jpg")
        val input = try {
            context.contentResolver.openInputStream(uri) ?: return null
        } catch (e: Exception) {
            return null
        }
        input.use { source ->
            FileOutputStream(original).use { sink -> source.copyTo(sink, 64 * 1024) }
        }
        if (!original.exists() || original.length() == 0L) {
            original.delete()
            return null
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(original.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            original.delete()
            return null
        }

        // 只留一个长边 1600 的预览图：列表和预览都用它，原图只在导出时用。
        val preview = File(previewDir, "$photoId.jpg")
        val sample = calculateSampleSize(bounds.outWidth, bounds.outHeight, 1600)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val decoded = try {
            BitmapFactory.decodeFile(original.absolutePath, opts)
        } catch (e: OutOfMemoryError) {
            null
        }
        if (decoded != null) {
            val rotated = applyExifRotation(original, decoded)
            FileOutputStream(preview).use { out ->
                rotated.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
            if (rotated !== decoded) decoded.recycle()
            rotated.recycle()
        }

        val takenAt = readTakenAt(original)
        val name = queryDisplayName(uri) ?: original.name

        return Imported(
            originalPath = original.absolutePath,
            previewPath = if (preview.exists()) preview.absolutePath else null,
            width = bounds.outWidth,
            height = bounds.outHeight,
            takenAt = takenAt,
            fileName = name,
        )
    }

    private fun calculateSampleSize(width: Int, height: Int, target: Int): Int {
        var sample = 1
        var longest = maxOf(width, height)
        while (longest / 2 >= target && sample < 16) {
            longest /= 2
            sample *= 2
        }
        return sample
    }

    private fun applyExifRotation(file: File, bitmap: Bitmap): Bitmap {
        val degrees = try {
            when (ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (e: Exception) {
            0f
        }
        if (degrees == 0f) return bitmap
        val matrix = Matrix().apply { postRotate(degrees) }
        return try {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (e: OutOfMemoryError) {
            bitmap
        }
    }

    private fun readTakenAt(file: File): Long? = try {
        val exif = ExifInterface(file.absolutePath)
        val raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
            ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
        if (raw.isNullOrBlank()) null else {
            val format = java.text.SimpleDateFormat("yyyy:MM:dd HH:mm:ss", java.util.Locale.US)
            format.parse(raw.trim())?.time
        }
    } catch (e: Exception) {
        null
    }

    private fun queryDisplayName(uri: Uri): String? = try {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val index = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && c.moveToFirst()) c.getString(index) else null
        }
    } catch (e: Exception) {
        null
    }

    fun readBitmap(path: String, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = calculateSampleSize(bounds.outWidth, bounds.outHeight, maxSide)
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return try {
            BitmapFactory.decodeFile(path, opts)
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    fun deleteFiles(paths: List<String>) {
        for (path in paths) {
            try {
                val file = File(path)
                if (file.exists()) file.delete()
            } catch (e: Exception) {
                // 删不掉就留着，下次进回收站还能看到
            }
        }
    }

    fun totalBytes(): Long {
        var total = 0L
        for (dir in listOf(originalDir, previewDir)) {
            dir.listFiles()?.forEach { total += it.length() }
        }
        return total
    }
}
