package com.konxi.photostory.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konxi.photostory.AppViewModel
import com.konxi.photostory.data.ProjectSummary
import com.konxi.photostory.ui.AppCard
import com.konxi.photostory.ui.Badge
import com.konxi.photostory.ui.Dim
import com.konxi.photostory.ui.EmptyState
import com.konxi.photostory.ui.LocalAppColors
import com.konxi.photostory.ui.PhotoImage
import com.konxi.photostory.ui.PrimaryButton
import com.konxi.photostory.ui.Route
import com.konxi.photostory.ui.SectionTitle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val homeDateFormat = SimpleDateFormat("M月d日 HH:mm", Locale.CHINA)

@Composable
fun HomePage(
    vm: AppViewModel,
    onOpenProject: (String) -> Unit,
    onPush: (Route) -> Unit,
) {
    val projects by vm.projects.collectAsState()
    val usage by vm.usage.collectAsState()
    val c = LocalAppColors.current
    var showCreate by remember { mutableStateOf(false) }

    val recent = projects.take(3)

    Column(modifier = Modifier.fillMaxSize().background(c.paper)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            Text(text = "照片故事", color = c.ink, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (projects.isEmpty()) {
                    "从一本相册开始"
                } else {
                    "共 ${usage.projectCount} 个项目 · ${usage.photoCount} 张照片"
                },
                color = c.ink3,
                fontSize = 12.5.sp,
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp),
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    BigAction(
                        title = "新建项目",
                        hint = "一本相册一个项目",
                        modifier = Modifier.weight(1f),
                        onClick = { showCreate = true },
                    )
                    BigAction(
                        title = "全部照片",
                        hint = "跨项目浏览",
                        modifier = Modifier.weight(1f),
                        onClick = { onPush(Route.Gallery) },
                    )
                }
            }

            if (recent.isNotEmpty()) {
                item {
                    SectionTitle("最近项目") {
                        Text(text = "全部 ›", color = c.copper, fontSize = 12.5.sp)
                    }
                }
                items(recent, key = { it.project.id }) { summary ->
                    ProjectRow(summary = summary, onClick = { onOpenProject(summary.project.id) })
                    Spacer(Modifier.height(10.dp))
                }
            } else {
                item {
                    EmptyState(
                        title = "还没有项目",
                        hint = "新建一个项目，把这次要整理的照片放进去。\n一个项目通常对应一次拍摄或一段旅程。",
                        action = {
                            PrimaryButton(
                                text = "新建项目",
                                modifier = Modifier.width(132.dp),
                                onClick = { showCreate = true },
                            )
                        },
                    )
                }
            }

            if (usage.deletedCount > 0) {
                item {
                    AppCard(
                        modifier = Modifier.padding(top = 6.dp),
                        onClick = { onPush(Route.Trash) },
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = "回收站", color = c.ink, fontSize = 13.5.sp)
                                Text(
                                    text = "${usage.deletedCount} 张待清理",
                                    color = c.ink3,
                                    fontSize = 11.5.sp,
                                )
                            }
                            Text(text = "›", color = c.ink3, fontSize = 16.sp)
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (showCreate) {
        NameDialog(
            title = "新建项目",
            initial = "",
            onDismiss = { showCreate = false },
            onConfirm = { name ->
                showCreate = false
                onOpenProject(vm.createProject(name))
            },
        )
    }
}

@Composable
private fun BigAction(
    title: String,
    hint: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = LocalAppColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(Dim.rMd))
            .background(c.surface)
            .clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        Text(text = title, color = c.ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(3.dp))
        Text(text = hint, color = c.ink3, fontSize = 11.5.sp)
    }
}

/** 项目卡：左图右文。封面缺失时靠底色过渡，不留白洞 */
@Composable
fun ProjectRow(summary: ProjectSummary, onClick: () -> Unit) {
    val c = LocalAppColors.current
    val project = summary.project
    AppCard(padding = PaddingValues(10.dp), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(66.dp)
                    .clip(RoundedCornerShape(Dim.rSm))
                    .background(c.copperSoft),
            ) {
                PhotoImage(
                    path = summary.coverPath,
                    maxSide = 260,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = project.name,
                    color = c.ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "${summary.photoCount} 张 · " + homeDateFormat.format(Date(project.updatedAt)),
                    color = c.ink3,
                    fontSize = 11.5.sp,
                )
                if (summary.photoCount > 0) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (summary.scoredCount > 0) {
                            Badge(text = "已评分 ${summary.scoredCount}", tone = c.cool)
                        }
                        if (summary.selectedCount > 0) {
                            Badge(text = "已选 ${summary.selectedCount}", tone = c.copper)
                        }
                        if (summary.failedCount > 0) {
                            Badge(text = "失败 ${summary.failedCount}", tone = c.bad)
                        }
                    }
                }
            }
            Text(text = "›", color = c.ink3, fontSize = 17.sp)
        }
    }
}

@Composable
fun NameDialog(
    title: String,
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val c = LocalAppColors.current
    var text by remember { mutableStateOf(initial) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.32f))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp)
                .clip(RoundedCornerShape(Dim.rLg))
                .background(c.surface)
                .clickable(enabled = false) {}
                .padding(20.dp),
        ) {
            Text(text = title, color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(14.dp))
            androidx.compose.foundation.text.BasicTextField(
                value = text,
                onValueChange = { text = it.take(40) },
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(color = c.ink, fontSize = 14.sp),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(c.copper),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Dim.rSm))
                    .background(c.surface2)
                    .padding(horizontal = 12.dp, vertical = 11.dp),
            )
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                com.konxi.photostory.ui.SecondaryButton(
                    text = "取消",
                    modifier = Modifier.width(84.dp),
                    onClick = onDismiss,
                )
                Spacer(Modifier.width(8.dp))
                PrimaryButton(
                    text = "确定",
                    modifier = Modifier.width(96.dp),
                    enabled = text.isNotBlank(),
                    onClick = { onConfirm(text.trim()) },
                )
            }
        }
    }
}
