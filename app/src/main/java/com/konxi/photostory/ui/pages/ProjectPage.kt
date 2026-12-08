package com.konxi.photostory.ui.pages

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.konxi.photostory.data.Chapter
import com.konxi.photostory.data.Photo
import com.konxi.photostory.data.Project
import com.konxi.photostory.ui.Badge
import com.konxi.photostory.ui.Chip
import com.konxi.photostory.ui.ConfirmDialog
import com.konxi.photostory.ui.Dim
import com.konxi.photostory.ui.EmptyState
import com.konxi.photostory.ui.LocalAppColors
import com.konxi.photostory.ui.PhotoImage
import com.konxi.photostory.ui.PrimaryButton
import com.konxi.photostory.ui.SecondaryButton
import com.konxi.photostory.ui.TopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ProjectPage(
    vm: AppViewModel,
    projectId: String,
    onBack: () -> Unit,
    onOpenBook: () -> Unit,
    onOpenPhoto: (String) -> Unit = {},
    onOpenAi: () -> Unit = {},
) {
    val c = LocalAppColors.current
    val scope = rememberCoroutineScope()
    var project by remember(projectId) { mutableStateOf<Project?>(null) }
    var photos by remember(projectId) { mutableStateOf<List<Photo>>(emptyList()) }
    var chapters by remember(projectId) { mutableStateOf<List<Chapter>>(emptyList()) }
    var loading by remember(projectId) { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }

    // 选择模式：进入后点图是「选/不选」，不进选择模式时点图是全屏预览
    var selecting by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Set<String>>(emptySet()) }
    var previewing by remember { mutableStateOf<Photo?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var showChapters by remember { mutableStateOf(false) }
    var aiHint by remember { mutableStateOf(false) }

    val job by vm.job.collectAsState()

    LaunchedEffect(projectId, reload, job) {
        loading = true
        val (p, list, chap) = withContext(Dispatchers.IO) {
            Triple(
                vm.repo.getProject(projectId),
                vm.repo.listPhotos(projectId),
                vm.repo.listChapters(projectId),
            )
        }
        project = p
        photos = list
        chapters = chap
        loading = false
    }

    val pickImages = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(60),
    ) { uris ->
        if (uris.isNotEmpty()) {
            vm.importPhotos(projectId, uris)
            reload++
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(c.paper)) {
        TopBar(
            title = project?.name ?: "项目",
            subtitle = if (photos.isEmpty()) "还没有照片" else "${photos.size} 张 · 已选 ${photos.count { it.selected }}",
            onBack = onBack,
            actions = {
                if (photos.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(c.copperSoft)
                            .clickable { onOpenBook() }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text(text = "成书", color = c.copperInk, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
            },
        )

        if (photos.isEmpty()) {
            EmptyState(
                title = "这个项目还没有照片",
                hint = "从相册导入。导入时会把原图复制进应用私有目录，\n之后即使相册里删掉了，这本相册仍能打开。",
                action = {
                    PrimaryButton(
                        text = "导入照片",
                        modifier = Modifier.width(150.dp),
                        onClick = { pickImages.launch(pickImageRequest()) },
                    )
                },
            )
        } else {
            ActionStrip(
                onImport = { pickImages.launch(pickImageRequest()) },
                onScore = {
                    vm.scorePhotos(photos)
                    reload++
                },
                onAi = {
                    if (vm.aiConfig.value.configured) {
                        vm.analyzeSelected(projectId)
                        reload++
                    } else {
                        aiHint = true
                    }
                },
                aiReady = vm.aiConfig.collectAsState().value.configured,
                onSelect = {
                    selecting = !selecting
                    if (!selecting) picked = emptySet()
                },
                selecting = selecting,
                onChapters = {
                    if (chapters.isEmpty()) {
                        vm.autoChapters(projectId)
                    }
                    showChapters = true
                    reload++
                },
            )

            Box(modifier = Modifier.weight(1f)) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(photos, key = { it.id }) { photo ->
                        PhotoCell(
                            photo = photo,
                            selecting = selecting,
                            picked = photo.id in picked,
                            onClick = {
                                if (selecting) {
                                    picked = if (photo.id in picked) picked - photo.id else picked + photo.id
                                } else {
                                    previewing = photo
                                }
                            },
                        )
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            }

            if (selecting) {
                SelectionBar(
                    count = picked.size,
                    onSelectAll = { picked = photos.map { it.id }.toSet() },
                    onClear = { picked = emptySet() },
                    onCover = {
                        picked.firstOrNull()?.let { vm.setCover(projectId, it) }
                        reload++
                    },
                    onDelete = { if (picked.isNotEmpty()) confirmDelete = true },
                )
            }
        }
    }

    previewing?.let { photo ->
        PhotoViewer(
            photo = photo,
            onClose = { previewing = null },
            onSelectToggle = {
                vm.setSelected(listOf(photo.id), !photo.selected)
                previewing = null
                reload++
            },
            onCover = {
                vm.setCover(projectId, photo.id)
                previewing = null
                reload++
            },
            onOpenDetail = {
                previewing = null
                onOpenPhoto(photo.id)
            },
        )
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = "删除 ${picked.size} 张照片",
            message = "照片会先进回收站，可以随时还原。",
            confirmText = "删除",
            danger = true,
            onConfirm = {
                confirmDelete = false
                vm.deletePhotos(picked.toList(), "已删除 ${picked.size} 张", projectId)
                picked = emptySet()
                selecting = false
                reload++
            },
            onCancel = { confirmDelete = false },
        )
    }

    if (showRename && project != null) {
        NameDialog(
            title = "重命名项目",
            initial = project!!.name,
            onDismiss = { showRename = false },
            onConfirm = { name ->
                showRename = false
                vm.renameProject(projectId, name)
                reload++
            },
        )
    }

    if (showChapters) {
        ChaptersSheet(
            chapters = chapters,
            onClose = { showChapters = false },
            onAuto = {
                vm.autoChapters(projectId)
                reload++
            },
            onDeleteChapter = { id ->
                scope.launch {
                    withContext(Dispatchers.IO) { vm.repo.deleteChapter(id) }
                    reload++
                }
            },
        )
    }

    if (aiHint) {
        ConfirmDialog(
            title = "还没配置 AI",
            message = "AI 是可选功能：填一个 OpenAI 兼容接口后，它可以看图给选用的照片写标题与故事。" +
                "不配置也能正常使用本地评分与成书。",
            confirmText = "去配置",
            onConfirm = {
                aiHint = false
                onOpenAi()
            },
            onCancel = { aiHint = false },
        )
    }
}

/** 顶部一排动作：导入 / 评分 / 多选 / 分章 */
@Composable
private fun ActionStrip(
    onImport: () -> Unit,
    onScore: () -> Unit,
    onAi: () -> Unit,
    aiReady: Boolean,
    onSelect: () -> Unit,
    selecting: Boolean,
    onChapters: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SmallAction(text = "导入", modifier = Modifier.weight(1f), onClick = onImport)
        SmallAction(text = "评分", modifier = Modifier.weight(1f), onClick = onScore)
        SmallAction(
            text = if (aiReady) "AI" else "AI·未配",
            modifier = Modifier.weight(1f),
            onClick = onAi,
        )
        SmallAction(text = if (selecting) "退出选择" else "多选", modifier = Modifier.weight(1f), onClick = onSelect)
        SmallAction(text = "分章", modifier = Modifier.weight(1f), onClick = onChapters)
    }
}

@Composable
private fun SmallAction(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = LocalAppColors.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(Dim.rSm))
            .background(c.surface)
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, color = c.ink2, fontSize = 12.5.sp)
    }
}

/** 一张缩略图：右下角分数、左上角选中勾 */
@Composable
private fun PhotoCell(
    photo: Photo,
    selecting: Boolean,
    picked: Boolean,
    onClick: () -> Unit,
) {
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
        if (photo.score != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.52f))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            ) {
                Text(
                    text = photo.score.toString(),
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        if (photo.selected && !selecting) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(c.copper),
            )
        }
        if (selecting) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(if (picked) c.copper else Color.Black.copy(alpha = 0.32f)),
                contentAlignment = Alignment.Center,
            ) {
                if (picked) {
                    Text(text = "✓", color = Color.White, fontSize = 10.sp)
                }
            }
        }
        if (photo.status == Photo.STATUS_FAILED) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.5f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(text = "读图失败", color = Color.White, fontSize = 9.5.sp)
            }
        }
    }
}

/** 选择模式下的底部操作条 */
@Composable
private fun SelectionBar(
    count: Int,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
    onCover: () -> Unit,
    onDelete: () -> Unit,
) {
    val c = LocalAppColors.current
    Column(modifier = Modifier.fillMaxWidth().background(c.surface)) {
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(c.line))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = "已选 $count", color = c.ink, fontSize = 13.sp, modifier = Modifier.weight(1f))
            TextAction(text = if (count == 0) "全选" else "清空", onClick = if (count == 0) onSelectAll else onClear)
            TextAction(text = "设封面", enabled = count > 0, onClick = onCover)
            TextAction(text = "删除", enabled = count > 0, danger = true, onClick = onDelete)
        }
    }
}

@Composable
private fun TextAction(text: String, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    val c = LocalAppColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            color = when {
                !enabled -> c.ink3.copy(alpha = 0.5f)
                danger -> c.bad
                else -> c.copper
            },
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** 全屏看图：点背景关闭，底部给两个明确动作 */
@Composable
private fun PhotoViewer(
    photo: Photo,
    onClose: () -> Unit,
    onSelectToggle: () -> Unit,
    onCover: () -> Unit,
    onOpenDetail: () -> Unit,
) {
    val c = LocalAppColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.94f))
            .clickable(onClick = onClose),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(top = 56.dp, bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)) {
                PhotoImage(
                    path = photo.previewPath ?: photo.originalPath,
                    maxSide = 1400,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = photo.fileName,
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (photo.score != null) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MiniMetric("综合", photo.score)
                    MiniMetric("清晰", photo.sharpness)
                    MiniMetric("曝光", photo.exposure)
                    MiniMetric("对比", photo.contrast)
                    MiniMetric("色彩", photo.colorfulness)
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ViewerAction(text = if (photo.selected) "取消选用" else "选用这张", onClick = onSelectToggle)
                ViewerAction(text = "设为封面", onClick = onCover)
                ViewerAction(text = "标题与故事", onClick = onOpenDetail)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "点空白处关闭",
                color = Color.White.copy(alpha = 0.4f),
                fontSize = 10.5.sp,
            )
        }
    }
}

@Composable
private fun MiniMetric(label: String, value: Int?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = (value ?: 0).toString(), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Text(text = label, color = Color.White.copy(alpha = 0.55f), fontSize = 9.5.sp)
    }
}

@Composable
private fun ViewerAction(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.14f))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) {
        Text(text = text, color = Color.White, fontSize = 12.5.sp)
    }
}

/** 章节面板：列出自动分好的组，可单独删除 */
@Composable
private fun ChaptersSheet(
    chapters: List<Chapter>,
    onClose: () -> Unit,
    onAuto: () -> Unit,
    onDeleteChapter: (String) -> Unit,
) {
    val c = LocalAppColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.32f))
            .clickable(onClick = onClose),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = Dim.rLg, topEnd = Dim.rLg))
                .background(c.surface)
                .clickable(enabled = false) {}
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "章节",
                    modifier = Modifier.weight(1f),
                    color = c.ink,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                TextAction(text = "重新分章", onClick = onAuto)
            }
            Spacer(Modifier.height(6.dp))
            if (chapters.isEmpty()) {
                Text(
                    text = "还没有章节。点「重新分章」按拍摄日期自动分组。",
                    color = c.ink3,
                    fontSize = 12.5.sp,
                )
            } else {
                chapters.forEach { chapter ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = chapter.title, color = c.ink, fontSize = 13.5.sp)
                            Text(
                                text = "${chapter.photoIds.size} 张",
                                color = c.ink3,
                                fontSize = 11.sp,
                            )
                        }
                        TextAction(text = "删除", danger = true, onClick = { onDeleteChapter(chapter.id) })
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            SecondaryButton(text = "关闭", modifier = Modifier.fillMaxWidth(), onClick = onClose)
        }
    }
}

/** 相册选择器的 MIME 过滤：只要图片 */
private fun pickImageRequest() = androidx.activity.result.PickVisualMediaRequest(
    ActivityResultContracts.PickVisualMedia.ImageOnly,
)
