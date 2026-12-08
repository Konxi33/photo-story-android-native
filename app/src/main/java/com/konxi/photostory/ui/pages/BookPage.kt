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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konxi.photostory.AppViewModel
import com.konxi.photostory.data.Chapter
import com.konxi.photostory.data.Photo
import com.konxi.photostory.data.Project
import com.konxi.photostory.ui.Caption
import com.konxi.photostory.ui.Dim
import com.konxi.photostory.ui.LocalAppColors
import com.konxi.photostory.ui.PhotoImage
import com.konxi.photostory.ui.TopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 成书预览：把选用的照片按章节排成一本可以往下翻的书。
 *
 * 只用「选用了的」照片 —— 评分的意义就是筛掉废片，
 * 如果成书里还是全部照片，那评分这一步就白做了。
 */
@Composable
fun BookPage(vm: AppViewModel, projectId: String, onBack: () -> Unit) {
    val c = LocalAppColors.current
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    var project by remember(projectId) { mutableStateOf<Project?>(null) }
    var photos by remember(projectId) { mutableStateOf<List<Photo>>(emptyList()) }
    var chapters by remember(projectId) { mutableStateOf<List<Chapter>>(emptyList()) }
    var exporting by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeOk by remember { mutableStateOf(true) }

    // 先排进缓存，再整份复制到用户选的位置：生成要几秒，
    // 期间用户可能直接关掉「另存为」，那样只能得到半份 PDF。
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        exporting = true
        notice = null
        scope.launch {
            try {
                val file = vm.buildBookPdf(projectId)
                    ?: throw IllegalStateException("没有可排版的照片")
                withContext(Dispatchers.IO) {
                    val out = context.contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("系统没有给出可写的位置")
                    out.use { stream -> file.inputStream().use { it.copyTo(stream) } }
                }
                notice = "已生成 ${(file.length() / 1024.0).let { "%.0f".format(it) }} KB 的 PDF"
                noticeOk = true
            } catch (e: Exception) {
                notice = "导出失败：${e.message ?: "未知错误"}"
                noticeOk = false
            } finally {
                exporting = false
            }
        }
    }

    LaunchedEffect(projectId) {
        val data = withContext(Dispatchers.IO) {
            Triple(
                vm.repo.getProject(projectId),
                vm.repo.listPhotos(projectId),
                vm.repo.listChapters(projectId),
            )
        }
        project = data.first
        photos = data.second
        chapters = data.third
    }

    val byId = remember(photos) { photos.associateBy { it.id } }
    val chosen = remember(photos) { photos.filter { it.selected } }
    // 有章节就按章节排；没章节就整本平铺
    val sections: List<Pair<String, List<Photo>>> = remember(chapters, byId, chosen) {
        if (chapters.isEmpty()) {
            if (chosen.isEmpty()) emptyList() else listOf("" to chosen)
        } else {
            chapters.map { chapter ->
                chapter.title to chapter.photoIds.mapNotNull { byId[it] }.filter { it.selected }
            }.filter { it.second.isNotEmpty() }
        }
    }
    val total = sections.sumOf { it.second.size }

    Column(modifier = Modifier.fillMaxSize().background(c.paper)) {
        TopBar(
            title = project?.name ?: "成书",
            subtitle = if (total == 0) "还没有选用照片" else "$total 张 · ${sections.size} 个章节",
            onBack = onBack,
            actions = {
                if (total > 0) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(c.copperSoft)
                            .clickable(enabled = !exporting) {
                                exportLauncher.launch(vm.suggestBookName(projectId))
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = if (exporting) "生成中…" else "导出 PDF",
                            color = c.copperInk,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            },
        )
        if (notice != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(Dim.rSm))
                    .background((if (noticeOk) c.good else c.bad).copy(alpha = 0.1f))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            ) {
                Text(
                    text = notice!!,
                    color = if (noticeOk) c.good else c.bad,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
            }
        }
        if (total == 0) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier.padding(horizontal = 40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "没有可排版的内容",
                        color = c.ink,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.height(8.dp))
                    Caption("回到项目里，选中要放进成书的照片（看图时长按或点「选用这张」）。")
                }
            }
            return@Column
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        ) {
            sections.forEach { (title, list) ->
                if (title.isNotBlank()) {
                    item(key = "h-$title") {
                        Text(
                            text = title,
                            modifier = Modifier.padding(top = 18.dp, bottom = 8.dp),
                            color = c.ink,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                itemsIndexed(list, key = { _, p -> p.id }) { index, photo ->
                    BookPhoto(photo = photo, index = index)
                    Spacer(Modifier.height(14.dp))
                }
            }
            item {
                Text(
                    text = "— 完 —",
                    modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                    color = c.ink3,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * 书里的一张：图 + 编号 + 标题/说明。
 * 图用 4:3 的框，横竖图都裁成同一个高度，翻起来才不跳。
 */
@Composable
private fun BookPhoto(photo: Photo, index: Int) {
    val c = LocalAppColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
                .clip(RoundedCornerShape(Dim.rMd))
                .background(c.surface2),
        ) {
            PhotoImage(
                path = photo.previewPath ?: photo.originalPath,
                maxSide = 900,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.42f))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "%02d".format(index + 1),
                    color = androidx.compose.ui.graphics.Color.White,
                    fontSize = 10.sp,
                )
            }
        }
        val title = photo.title?.takeIf { it.isNotBlank() }
        if (title != null) {
            Spacer(Modifier.height(8.dp))
            Text(text = title, color = c.ink, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
        }
        photo.note?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(3.dp))
            Text(text = it, color = c.ink3, fontSize = 11.5.sp, lineHeight = 17.sp)
        }
    }
}
