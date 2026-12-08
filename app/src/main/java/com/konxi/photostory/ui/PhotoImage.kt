package com.konxi.photostory.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.collection.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 图片加载：从私有目录读文件 → 按目标尺寸降采样 → 进内存 LRU。
 *
 * 不用 Coil：它默认按 View 尺寸自动算 inSampleSize，行为不错，但会带进一堆
 * 协程/网络/动画的间接依赖；我们只需要「读本地文件」这一件事，自己写三十行更可控。
 */
object ImageCache {

    private val cache = LruCache<String, Bitmap>(48)

    fun key(path: String, maxSide: Int) = "$path@$maxSide"

    fun get(path: String, maxSide: Int): Bitmap? = cache.get(key(path, maxSide))

    fun put(path: String, maxSide: Int, bitmap: Bitmap) {
        cache.put(key(path, maxSide), bitmap)
    }

    fun clear() = cache.evictAll()

    fun load(path: String, maxSide: Int): Bitmap? {
        get(path, maxSide)?.let { return it }
        val file = File(path)
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        var longest = maxOf(bounds.outWidth, bounds.outHeight)
        while (longest / 2 >= maxSide && sample < 16) {
            longest /= 2
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bitmap = try {
            BitmapFactory.decodeFile(path, opts)
        } catch (e: OutOfMemoryError) {
            null
        }
        if (bitmap != null) put(path, maxSide, bitmap)
        return bitmap
    }
}

/**
 * 一张本地图片。path 为空或文件丢失时显示中性占位框，
 * 而不是留一块透明——透明会让整行卡片看起来像渲染坏了。
 */
@Composable
fun PhotoImage(
    path: String?,
    maxSide: Int = 600,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val c = LocalAppColors.current
    var bitmap by remember(path, maxSide) { mutableStateOf(ImageCache.get(path ?: "", maxSide)) }
    var failed by remember(path) { mutableStateOf(false) }

    LaunchedEffect(path, maxSide) {
        if (path == null) {
            failed = true
            return@LaunchedEffect
        }
        if (bitmap == null) {
            val loaded = withContext(Dispatchers.IO) { ImageCache.load(path, maxSide) }
            if (loaded == null) failed = true else bitmap = loaded
        }
    }

    Box(modifier = modifier.background(c.surface2), contentAlignment = Alignment.Center) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale,
            )
        } else if (!failed) {
            // 解码中：什么都不画，靠底色过渡，避免闪一下图标
        } else {
            Text(text = "无图", color = c.ink3, fontSize = androidx.compose.ui.unit.TextUnit(10f, androidx.compose.ui.unit.TextUnitType.Sp))
        }
    }
}
