package com.konxi.photostory.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konxi.photostory.AppViewModel
import com.konxi.photostory.data.Photo
import com.konxi.photostory.ui.Chip
import com.konxi.photostory.ui.Dim
import com.konxi.photostory.ui.EmptyState
import com.konxi.photostory.ui.LocalAppColors
import com.konxi.photostory.ui.PhotoImage
import com.konxi.photostory.ui.TopBar

/**
 * 照片库：跨项目看所有照片。
 * 这里刻意不做搜索框 —— 几百张照片时，按项目筛比打字更快，
 * 真需要找某一张，用户会进对应项目里看。
 */
@Composable
fun GalleryPage(vm: AppViewModel, onOpenPhoto: (String, String) -> Unit = { _, _ -> }) {
    val rows by vm.allPhotos.collectAsState()
    val c = LocalAppColors.current
    var filter by remember { mutableStateOf(0) } // 0 全部 1 已选 2 未评分

    val photos = remember(rows, filter) {
        when (filter) {
            1 -> rows.filter { it.first.selected }
            2 -> rows.filter { it.first.status == Photo.STATUS_NEW }
            else -> rows
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(c.paper)) {
        TopBar(
            title = "照片",
            subtitle = "${rows.size} 张",
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Chip(text = "全部", selected = filter == 0, onClick = { filter = 0 })
            Chip(text = "已选用", selected = filter == 1, onClick = { filter = 1 })
            Chip(text = "未评分", selected = filter == 2, onClick = { filter = 2 })
        }

        if (photos.isEmpty()) {
            EmptyState(
                title = if (rows.isEmpty()) "还没有照片" else "这个筛选下没有照片",
                hint = if (rows.isEmpty()) {
                    "照片来自各个项目。先进项目，从相册导入。"
                } else {
                    "换一个筛选条件看看。"
                },
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(photos, key = { it.first.id }) { (photo, projectName) ->
                    GalleryCell(
                        photo = photo,
                        projectName = projectName,
                        onClick = { onOpenPhoto(photo.projectId, photo.id) },
                    )
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun GalleryCell(photo: Photo, projectName: String, onClick: () -> Unit) {
    val c = LocalAppColors.current
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(Dim.rSm))
            .background(c.surface2)
            .clickable(onClick = onClick),
    ) {
        PhotoImage(
            path = photo.previewPath ?: photo.originalPath,
            maxSide = 320,
            modifier = Modifier.fillMaxSize(),
        )
        // 底部压一条渐变压暗，保证项目名在浅色照片上也读得清
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(20.dp)
                .background(Color.Black.copy(alpha = 0.30f)),
        )
        Text(
            text = projectName,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 5.dp, vertical = 3.dp),
            color = Color.White,
            fontSize = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (photo.selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(13.dp)
                    .clip(CircleShape)
                    .background(c.copper),
            )
        }
    }
}
