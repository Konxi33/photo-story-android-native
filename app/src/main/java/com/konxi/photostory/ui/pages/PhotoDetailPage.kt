package com.konxi.photostory.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konxi.photostory.AppViewModel
import com.konxi.photostory.data.Photo
import com.konxi.photostory.media.AiError
import com.konxi.photostory.ui.AppCard
import com.konxi.photostory.ui.Caption
import com.konxi.photostory.ui.Dim
import com.konxi.photostory.ui.Divider
import com.konxi.photostory.ui.LocalAppColors
import com.konxi.photostory.ui.PhotoImage
import com.konxi.photostory.ui.PrimaryButton
import com.konxi.photostory.ui.SectionTitle
import com.konxi.photostory.ui.SettingRow
import com.konxi.photostory.ui.TopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 单张照片：看大图、改标题与故事、让 AI 写一遍。
 *
 * 为什么是独立一页而不是图上的弹层：写完一段故事要几十秒，
 * 弹层里打字时背景那张图会一直重绘，输入框还会被键盘顶来顶去；
 * 独立页还能顺手上下滚动看 AI 给的分项与建议。
 *
 * 保存策略：标题/故事/注释在本地是「改了才算」，点「保存」才落库 ——
 * 免得打到一半被返回键带走。AI 分析的结果则直接落库（那是一次网络请求的产物，
 * 用户没理由再点一次保存）。
 */
@Composable
fun PhotoDetailPage(
    vm: AppViewModel,
    projectId: String,
    photoId: String,
    onBack: () -> Unit,
) {
    val c = LocalAppColors.current
    val scope = rememberCoroutineScope()

    var photo by remember(photoId) { mutableStateOf<Photo?>(null) }
    var loading by remember(photoId) { mutableStateOf(true) }
    var reload by remember { mutableStateOf(0) }

    var title by remember(photoId) { mutableStateOf("") }
    var story by remember(photoId) { mutableStateOf("") }
    var note by remember(photoId) { mutableStateOf("") }
    var loadedOnce by remember(photoId) { mutableStateOf(false) }

    var description by remember(photoId) { mutableStateOf("") }
    var aiError by remember { mutableStateOf<String?>(null) }
    var aiDone by remember { mutableStateOf(false) }
    var showAiInput by remember { mutableStateOf(false) }

    val analyzingIds by vm.analyzing.collectAsState()
    val analyzing = photoId in analyzingIds
    val config by vm.aiConfig.collectAsState()

    LaunchedEffect(photoId, reload) {
        loading = true
        val p = withContext(Dispatchers.IO) { vm.repo.getPhoto(photoId) }
        photo = p
        if (p != null && !loadedOnce) {
            title = p.title.orEmpty()
            story = p.story.orEmpty()
            note = p.note.orEmpty()
            loadedOnce = true
        }
        if (p != null) {
            // AI 回来后用的是库里的最新值，重载时同步一次编辑框
            if (reload > 0) {
                title = p.title.orEmpty()
                story = p.story.orEmpty()
                note = p.note.orEmpty()
            }
        }
        loading = false
    }

    val current = photo
    val dirty = current != null &&
        (title != current.title.orEmpty() || story != current.story.orEmpty() || note != current.note.orEmpty())

    fun saveEdits() {
        val p = photo ?: return
        vm.updatePhoto(
            p.copy(
                title = title.trim().ifBlank { null },
                story = story.trim().ifBlank { null },
                note = note.trim().ifBlank { null },
            ),
        )
        reload++
    }

    Column(modifier = Modifier.fillMaxSize().background(c.paper)) {
        TopBar(
            title = "照片",
            subtitle = current?.fileName,
            onBack = onBack,
            actions = {
                if (dirty) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(c.copperSoft)
                            .clickable { saveEdits() }
                            .padding(horizontal = 13.dp, vertical = 7.dp),
                    ) {
                        Text("保存", color = c.copperInk, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
            },
        )

        if (loading && current == null) {
            com.konxi.photostory.ui.LoadingBlock()
            return@Column
        }
        if (current == null) {
            com.konxi.photostory.ui.EmptyState(
                title = "这张照片不在了",
                hint = "可能已经被删除并清空。返回项目重新选一张。",
                action = {
                    PrimaryButton(text = "返回", modifier = Modifier.width(120.dp), onClick = onBack)
                },
            )
            return@Column
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(
                        if (current.width > 0 && current.height > 0) {
                            current.width.toFloat() / current.height.toFloat()
                        } else {
                            4f / 3f
                        },
                    )
                    .clip(RoundedCornerShape(Dim.rMd))
                    .background(c.surface2),
            ) {
                PhotoImage(
                    path = current.previewPath ?: current.originalPath,
                    maxSide = 1600,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToggleChip(
                    text = if (current.selected) "已选用" else "选用这张",
                    active = current.selected,
                    onClick = {
                        vm.setSelected(listOf(current.id), !current.selected)
                        reload++
                    },
                )
                ToggleChip(
                    text = "设为封面",
                    active = false,
                    onClick = {
                        vm.setCover(projectId, current.id)
                        reload++
                    },
                )
                ToggleChip(
                    text = "重新本地评分",
                    active = false,
                    onClick = {
                        vm.scorePhotos(listOf(current), force = true)
                        reload++
                    },
                )
            }

            if (current.score != null) {
                SectionTitle("分数")
                AppCard {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        BigScore("综合", current.score, Modifier.weight(1f))
                        BigScore("清晰", current.sharpness, Modifier.weight(1f))
                        BigScore("曝光", current.exposure, Modifier.weight(1f))
                        BigScore("构图", current.contrast, Modifier.weight(1f))
                        BigScore("色彩", current.colorfulness, Modifier.weight(1f))
                    }
                    current.note?.takeIf { it.isNotBlank() }?.let {
                        Spacer(Modifier.height(12.dp))
                        Divider()
                        Spacer(Modifier.height(10.dp))
                        Caption(it)
                    }
                }
            }

            SectionTitle("标题与故事") {
                if (dirty) {
                    Text(
                        text = "未保存",
                        color = c.warn,
                        fontSize = 11.5.sp,
                    )
                }
            }
            AppCard {
                EditField(
                    label = "标题",
                    value = title,
                    hint = "一行就够，比如「雨后的巷口」",
                    maxLines = 1,
                    onChange = { title = it.take(40) },
                )
                Spacer(Modifier.height(14.dp))
                EditField(
                    label = "故事",
                    value = story,
                    hint = "这张照片背后发生了什么。这张会印进成书。",
                    maxLines = 12,
                    minHeight = 130.dp,
                    onChange = { story = it.take(2000) },
                )
                Spacer(Modifier.height(14.dp))
                EditField(
                    label = "私人注释",
                    value = note,
                    hint = "只给自己看的备忘，可以写地点、人名、当时的光圈",
                    maxLines = 4,
                    minHeight = 70.dp,
                    onChange = { note = it.take(500) },
                )
            }

            SectionTitle("AI 帮你写")
            AppCard {
                if (!config.configured) {
                    Caption("还没配置 AI 接口。配置一次后，这里可以看图写标题、故事，并按画面质量打分。")
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton(text = "去配置 AI", onClick = { onBack() })
                } else {
                    Caption(
                        "模型会看图写一段标题和故事，同时给出构图、光线、色彩、主体、时机、技术的分项。" +
                            "写出来的东西可以再改 —— 它只是把空白填上，不是替你定稿。",
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton(
                            text = if (analyzing) "分析中" else "AI 分析这张",
                            modifier = Modifier.weight(1f),
                            loading = analyzing,
                            enabled = !analyzing,
                            onClick = {
                                aiError = null
                                aiDone = false
                                scope.launch {
                                    try {
                                        vm.analyzePhoto(current, description.takeIf { it.isNotBlank() })
                                        aiDone = true
                                        reload++
                                    } catch (e: AiError) {
                                        aiError = e.message ?: "分析失败"
                                    } catch (e: Exception) {
                                        aiError = e.message ?: "分析失败"
                                    }
                                }
                            },
                        )
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(Dim.rSm))
                                .background(c.surface2)
                                .clickable { showAiInput = !showAiInput },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (showAiInput) "−" else "+",
                                color = c.ink2,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Light,
                            )
                        }
                    }
                    if (showAiInput) {
                        Spacer(Modifier.height(12.dp))
                        EditField(
                            label = "补一句背景（可选）",
                            value = description,
                            hint = "比如「这是外婆家的院子，1998 年夏天」—— 模型会当成事实写进去",
                            maxLines = 3,
                            minHeight = 64.dp,
                            onChange = { description = it.take(300) },
                        )
                    }
                    aiError?.let {
                        Spacer(Modifier.height(12.dp))
                        Note(text = it, tone = c.bad)
                    }
                    if (aiDone) {
                        Spacer(Modifier.height(12.dp))
                        Note(text = "分析完成，标题与故事已写回。可以在上面继续改。", tone = c.good)
                    }
                }
            }

            SectionTitle("照片信息")
            AppCard(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                SettingRow("文件名", value = current.fileName)
                Divider()
                SettingRow(
                    "尺寸",
                    value = if (current.width > 0) "${current.width} × ${current.height}" else "未知",
                )
                Divider()
                SettingRow(
                    "格式",
                    value = current.originalPath.substringAfterLast('.', "").uppercase().ifBlank { "未知" },
                )
            }

            Spacer(Modifier.height(40.dp))
        }

        if (dirty) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(c.surface)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                PrimaryButton(text = "保存标题与故事", modifier = Modifier.fillMaxWidth(), onClick = { saveEdits() })
            }
        }
    }
}

@Composable
private fun BigScore(label: String, value: Int?, modifier: Modifier = Modifier) {
    val c = LocalAppColors.current
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value?.toString() ?: "—",
            color = if (value == null) c.ink3 else c.ink,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(text = label, color = c.ink3, fontSize = 10.5.sp)
    }
}

@Composable
private fun ToggleChip(text: String, active: Boolean, onClick: () -> Unit) {
    val c = LocalAppColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) c.copper else c.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = text,
            color = if (active) Color.White else c.ink2,
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

@Composable
private fun Note(text: String, tone: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Dim.rSm))
            .background(tone.copy(alpha = 0.1f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(text = text, color = tone, fontSize = 12.sp, lineHeight = 18.sp)
    }
}

/** 带标签的多行输入框：自己画，Material 的 OutlinedTextField 在深色下描边会发灰 */
@Composable
private fun EditField(
    label: String,
    value: String,
    hint: String,
    maxLines: Int,
    onChange: (String) -> Unit,
    minHeight: androidx.compose.ui.unit.Dp = 46.dp,
) {
    val c = LocalAppColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(text = label, color = c.ink2, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Dim.rSm))
                .background(c.surface2)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            if (value.isBlank()) {
                Text(text = hint, color = c.ink3, fontSize = 12.5.sp, lineHeight = 19.sp)
            }
            BasicTextField(
                value = value,
                onValueChange = onChange,
                textStyle = TextStyle(color = c.ink, fontSize = 14.sp, lineHeight = 21.sp),
                cursorBrush = SolidColor(c.copper),
                maxLines = maxLines,
                modifier = Modifier.fillMaxWidth().height(minHeight.coerceAtLeast(24.dp)),
            )
        }
    }
}
