package com.konxi.photostory.ui.pages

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konxi.photostory.AppViewModel
import com.konxi.photostory.ui.AppCard
import com.konxi.photostory.ui.Caption
import com.konxi.photostory.ui.ConfirmDialog
import com.konxi.photostory.ui.Dim
import com.konxi.photostory.ui.Divider
import com.konxi.photostory.ui.ImageCache
import com.konxi.photostory.ui.LocalAppColors
import com.konxi.photostory.ui.PrimaryButton
import com.konxi.photostory.ui.SecondaryButton
import com.konxi.photostory.ui.SectionTitle
import com.konxi.photostory.ui.TopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 存储与清理。
 *
 * 这里的数字都来自真实文件长度（不是估算），因为用户来这一页
 * 往往是手机空间告急，给他一个「大概」没有意义。
 */
@Composable
fun StoragePage(vm: AppViewModel, onBack: () -> Unit) {
    val c = LocalAppColors.current
    val usage by vm.usage.collectAsState()
    val scope = rememberCoroutineScope()
    var bytes by remember { mutableStateOf(0L) }
    var confirmPurge by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }

    // 每次进来重算一次真实占用：数据库行数可能对不上磁盘（比如历史遗留文件）
    androidx.compose.runtime.LaunchedEffect(Unit) {
        bytes = withContext(Dispatchers.IO) { vm.images.totalBytes() }
    }

    Column(modifier = Modifier.fillMaxSize().background(c.paper)) {
        TopBar(title = "存储", subtitle = formatBytes(bytes), onBack = onBack)
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            SectionTitle("占用")
            AppCard {
                StatRow(label = "照片文件", value = formatBytes(bytes), hint = "原图 + 预览图")
                Divider(modifier = Modifier.padding(vertical = 10.dp))
                StatRow(label = "照片", value = "${usage.photoCount} 张")
                Divider(modifier = Modifier.padding(vertical = 10.dp))
                StatRow(label = "回收站", value = "${usage.deletedCount} 张")
                Divider(modifier = Modifier.padding(vertical = 10.dp))
                StatRow(label = "项目", value = "${usage.projectCount} 个")
            }

            SectionTitle("清理")
            AppCard {
                Caption(
                    "清理内存缓存不影响任何照片，只是让再次看图时重新解码一遍。" +
                        "回收站清理会真的删掉文件，做了就不能还原。",
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton(
                        text = "清内存缓存",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            ImageCache.clear()
                            toast = "已清空内存缓存"
                        },
                    )
                    SecondaryButton(
                        text = "清空回收站",
                        modifier = Modifier.weight(1f),
                        enabled = usage.deletedCount > 0,
                        onClick = { confirmPurge = true },
                    )
                }
            }

            SectionTitle("说明")
            AppCard {
                Caption(
                    "照片全部存在应用私有目录（/data/data/…/files/assets），" +
                        "卸载应用即全部清除，不会残留在相册里。\n\n" +
                        "备份：把原图从系统相册另存即可，本应用不修改相册里的原文件。",
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmPurge) {
        ConfirmDialog(
            title = "清空回收站",
            message = "${usage.deletedCount} 张照片会被彻底删除，不可撤销。",
            confirmText = "清空",
            danger = true,
            onConfirm = {
                confirmPurge = false
                scope.launch {
                    vm.purgeAllTrash()
                    bytes = withContext(Dispatchers.IO) { vm.images.totalBytes() }
                    toast = "回收站已清空"
                }
            },
            onCancel = { confirmPurge = false },
        )
    }

    toast?.let { text ->
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Row(
                modifier = Modifier
                    .padding(bottom = 90.dp)
                    .clip(RoundedCornerShape(Dim.rMd))
                    .background(c.ink)
                    .clickable { toast = null }
                    .padding(horizontal = 18.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = text, color = c.paper, fontSize = 12.5.sp)
            }
        }
    }
}

@Composable
private fun StatRow(label: String, value: String, hint: String? = null) {
    val c = LocalAppColors.current
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, color = c.ink, fontSize = 14.sp)
            if (hint != null) {
                Text(text = hint, color = c.ink3, fontSize = 11.sp)
            }
        }
        Text(text = value, color = c.ink2, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}
