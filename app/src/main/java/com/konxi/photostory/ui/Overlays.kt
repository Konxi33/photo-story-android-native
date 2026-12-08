package com.konxi.photostory.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konxi.photostory.AppViewModel

/**
 * 全局任务胶囊：导入/评分进行时悬在底部标签栏上方。
 *
 * 这个组件存在的理由：批量评分几十张要几十秒，用户会切走去看别的页面。
 * 如果进度只画在发起任务的那一页，切走就等于「失联」—— 会以为卡死了。
 */
@Composable
fun JobPill(vm: AppViewModel) {
    val job by vm.job.collectAsState()
    val c = LocalAppColors.current
    val current = job
    AnimatedVisibility(
        visible = current != null,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 0.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            if (current != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 74.dp)
                        .clip(RoundedCornerShape(Dim.rMd))
                        .background(c.ink)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        color = c.paper,
                        strokeWidth = 1.8.dp,
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = current.label,
                            color = c.paper,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "${current.done} / ${current.total}" +
                                if (current.failed > 0) "　失败 ${current.failed}" else "",
                            color = c.paper.copy(alpha = 0.72f),
                            fontSize = 11.sp,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { vm.cancelJob() }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(text = "停止", color = c.paper, fontSize = 11.5.sp)
                    }
                }
            }
        }
    }
}

/** 删除后的撤回条：只显示一条，新的删除会顶掉旧的 */
@Composable
fun UndoBar(vm: AppViewModel) {
    val slot by vm.undo.collectAsState()
    val c = LocalAppColors.current
    val current = slot
    AnimatedVisibility(
        visible = current != null,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            if (current != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 74.dp)
                        .clip(RoundedCornerShape(Dim.rSm))
                        .background(c.ink)
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = current.label,
                        modifier = Modifier.weight(1f),
                        color = c.paper,
                        fontSize = 12.5.sp,
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(c.copper)
                            .clickable { vm.undoDelete() }
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                    ) {
                        Text(text = "撤销", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { vm.dismissUndo() }
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                    ) {
                        Text(text = "×", color = c.paper.copy(alpha = 0.7f), fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

/** 确认对话框（自绘，避免 Material AlertDialog 的圆角与按钮排布差异） */
@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmText: String = "确定",
    cancelText: String = "取消",
    danger: Boolean = false,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val c = LocalAppColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.32f))
            .clickable(onClick = onCancel)
            .padding(28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Dim.rLg))
                .background(c.surface)
                .clickable(enabled = false) {}
                .padding(20.dp),
        ) {
            Text(text = title, color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(text = message, color = c.ink2, fontSize = 13.sp, lineHeight = 20.sp)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(Dim.rSm))
                        .clickable(onClick = onCancel)
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Text(text = cancelText, color = c.ink2, fontSize = 13.5.sp)
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(Dim.rSm))
                        .background(if (danger) c.bad else c.copper)
                        .clickable(onClick = onConfirm)
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Text(
                        text = confirmText,
                        color = Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}
