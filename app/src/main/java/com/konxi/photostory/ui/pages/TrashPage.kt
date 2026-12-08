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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konxi.photostory.AppViewModel
import com.konxi.photostory.data.Photo
import com.konxi.photostory.ui.ConfirmDialog
import com.konxi.photostory.ui.Dim
import com.konxi.photostory.ui.EmptyState
import com.konxi.photostory.ui.LocalAppColors
import com.konxi.photostory.ui.PhotoImage
import com.konxi.photostory.ui.PrimaryButton
import com.konxi.photostory.ui.SecondaryButton
import com.konxi.photostory.ui.TopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 回收站：软删除的照片在这里，可还原或彻底删除 */
@Composable
fun TrashPage(vm: AppViewModel, onBack: () -> Unit) {
    val c = LocalAppColors.current
    var rows by remember { mutableStateOf<List<Pair<Photo, String>>>(emptyList()) }
    var reload by remember { mutableIntStateOf(0) }
    var picked by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmPurge by remember { mutableStateOf(false) }
    var confirmAll by remember { mutableStateOf(false) }

    LaunchedEffect(reload) {
        rows = withContext(Dispatchers.IO) { vm.listTrash() }
        picked = picked.intersect(rows.map { it.first.id }.toSet())
    }

    Column(modifier = Modifier.fillMaxSize().background(c.paper)) {
        TopBar(
            title = "回收站",
            subtitle = if (rows.isEmpty()) "空" else "${rows.size} 张",
            onBack = onBack,
            actions = {
                if (rows.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { confirmAll = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(text = "清空", color = c.bad, fontSize = 12.5.sp)
                    }
                }
            },
        )

        if (rows.isEmpty()) {
            EmptyState(
                title = "回收站是空的",
                hint = "在项目里删除的照片会先到这里，随时能还原。\n彻底删除才会真正清掉文件。",
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(rows, key = { it.first.id }) { (photo, projectName) ->
                    val isPicked = photo.id in picked
                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(Dim.rSm))
                            .background(c.surface2)
                            .clickable {
                                picked = if (isPicked) picked - photo.id else picked + photo.id
                            },
                    ) {
                        PhotoImage(
                            path = photo.previewPath ?: photo.originalPath,
                            maxSide = 320,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(4.dp)
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(if (isPicked) c.copper else Color.Black.copy(alpha = 0.3f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isPicked) Text(text = "✓", color = Color.White, fontSize = 10.sp)
                        }
                        Text(
                            text = projectName,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(horizontal = 5.dp, vertical = 3.dp),
                            color = Color.White,
                            fontSize = 9.sp,
                            maxLines = 1,
                            style = androidx.compose.ui.text.TextStyle(
                                shadow = androidx.compose.ui.graphics.Shadow(
                                    color = Color.Black.copy(alpha = 0.6f),
                                    blurRadius = 3f,
                                ),
                            ),
                        )
                    }
                }
                item { Spacer(Modifier.height(80.dp)) }
            }

            Column(modifier = Modifier.fillMaxWidth().background(c.surface)) {
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(c.line))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SecondaryButton(
                        text = if (picked.isEmpty()) "全选" else "取消选择",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            picked = if (picked.isEmpty()) rows.map { it.first.id }.toSet() else emptySet()
                        },
                    )
                    PrimaryButton(
                        text = if (picked.isEmpty()) "还原" else "还原 ${picked.size} 张",
                        modifier = Modifier.weight(1f),
                        enabled = picked.isNotEmpty(),
                        onClick = {
                            vm.restoreFromTrash(picked.toList())
                            picked = emptySet()
                            reload++
                        },
                    )
                    SecondaryButton(
                        text = "彻底删除",
                        modifier = Modifier.weight(1f),
                        onClick = { if (picked.isNotEmpty()) confirmPurge = true },
                    )
                }
            }
        }
    }

    if (confirmPurge) {
        ConfirmDialog(
            title = "彻底删除 ${picked.size} 张",
            message = "这一步不可撤销，图片文件会从设备上清掉。",
            confirmText = "彻底删除",
            danger = true,
            onConfirm = {
                confirmPurge = false
                vm.purgeFromTrash(picked.toList())
                picked = emptySet()
                reload++
            },
            onCancel = { confirmPurge = false },
        )
    }

    if (confirmAll) {
        ConfirmDialog(
            title = "清空回收站",
            message = "回收站里的 ${rows.size} 张照片会被彻底删除，不可撤销。",
            confirmText = "清空",
            danger = true,
            onConfirm = {
                confirmAll = false
                vm.purgeAllTrash()
                picked = emptySet()
                reload++
            },
            onCancel = { confirmAll = false },
        )
    }
}
