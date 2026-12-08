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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konxi.photostory.AppViewModel
import com.konxi.photostory.data.AiConfig
import com.konxi.photostory.ui.AppCard
import com.konxi.photostory.ui.Caption
import com.konxi.photostory.ui.Dim
import com.konxi.photostory.ui.Divider
import com.konxi.photostory.ui.LocalAppColors
import com.konxi.photostory.ui.Route
import com.konxi.photostory.ui.SectionTitle
import com.konxi.photostory.ui.SettingRow
import com.konxi.photostory.ui.TopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsPage(vm: AppViewModel, onPush: (Route) -> Unit) {
    val prefs by vm.prefsFlow.collectAsState()
    val usage by vm.usage.collectAsState()
    val aiConfig by vm.aiConfig.collectAsState()
    val c = LocalAppColors.current
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current

    var busy by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeOk by remember { mutableStateOf(true) }

    // 备份导出：先算好 JSON，再交给系统「另存为」。不用 SAF 写缓存中转，
    // 因为 JSON 可能几 MB，内存里过一次完全无压力，少一个临时文件少一处漏。
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = "export"
        scope.launch {
            try {
                val json = vm.buildBackupJson()
                withContext(Dispatchers.IO) {
                    val out = context.contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("系统没有给出可写的位置")
                    out.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                }
                notice = "已导出 ${(json.toByteArray().size / 1024.0).let { "%.0f".format(it) }} KB"
                noticeOk = true
            } catch (e: Exception) {
                notice = "导出失败：${e.message ?: "未知错误"}"
                noticeOk = false
            } finally {
                busy = null
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = "import"
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        input.bufferedReader(Charsets.UTF_8).readText()
                    } ?: throw IllegalStateException("读不到这个文件")
                }
                val added = vm.importBackup(text)
                notice = if (added > 0) "导入完成，新增 $added 个项目" else "这份备份里的项目都已经有了"
                noticeOk = true
            } catch (e: IllegalArgumentException) {
                notice = "这不是有效的备份文件：${e.message ?: ""}"
                noticeOk = false
            } catch (e: Exception) {
                notice = "导入失败：${e.message ?: "未知错误"}"
                noticeOk = false
            } finally {
                busy = null
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(c.paper)) {
        TopBar(title = "我的")
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            SectionTitle("外观")
            AppCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "深色模式", color = c.ink, fontSize = 14.sp)
                        Text(
                            text = "夜间看书不刺眼",
                            color = c.ink3,
                            fontSize = 11.5.sp,
                        )
                    }
                    Switch(
                        checked = prefs.dark,
                        onCheckedChange = { vm.setDark(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = androidx.compose.ui.graphics.Color.White,
                            checkedTrackColor = c.copper,
                        ),
                    )
                }
                Divider(modifier = Modifier.padding(vertical = 12.dp))
                Text(text = "字号", color = c.ink, fontSize = 14.sp)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "按自己的眼睛调，四档循环",
                    color = c.ink3,
                    fontSize = 11.5.sp,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("标准" to 0, "偏大" to 1, "大" to 2, "特大" to 3).forEach { (label, step) ->
                        FontStepChip(
                            label = label,
                            selected = prefs.fontStep == step,
                            onClick = { vm.setFontStep(step) },
                        )
                    }
                }
            }

            SectionTitle("AI")
            AppCard {
                SettingRow(
                    title = "AI 写作与评分",
                    hint = if (aiConfig.configured) {
                        "${aiConfig.model} · Key ${AiConfig.maskKey(aiConfig.apiKey)}"
                    } else {
                        "填一个 OpenAI 兼容接口，让它看图写标题和故事"
                    },
                    value = if (aiConfig.configured) "已开启" else "未配置",
                    onClick = { onPush(Route.Ai) },
                )
            }

            SectionTitle("数据")
            AppCard {
                SettingRow(
                    title = "存储与备份",
                    hint = "查看占用、清理缓存",
                    value = formatBytes(usage.bytes),
                    onClick = { onPush(Route.Storage) },
                )
                Divider()
                SettingRow(
                    title = "回收站",
                    hint = "删掉的照片先放这里",
                    value = "${usage.deletedCount} 张",
                    onClick = { onPush(Route.Trash) },
                )
                Divider()
                SettingRow(
                    title = "导出全量备份",
                    hint = "项目、照片信息、评分、故事打成一个 JSON；不含图片文件本身",
                    value = if (busy == "export") "导出中…" else null,
                    onClick = if (busy == null) { { exportLauncher.launch(vm.suggestBackupName()) } } else null,
                )
                Divider()
                SettingRow(
                    title = "从备份恢复",
                    hint = "合并导入：同 id 的项目会跳过，不会覆盖你现在的数据",
                    value = when (busy) {
                        "import" -> "导入中…"
                        else -> null
                    },
                    onClick = if (busy == null) { { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) } } else null,
                )
            }
            if (notice != null) {
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Dim.rSm))
                        .background((if (noticeOk) c.good else c.bad).copy(alpha = 0.1f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = notice!!,
                        color = if (noticeOk) c.good else c.bad,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    )
                }
            }

            SectionTitle("关于")
            AppCard {
                SettingRow(title = "版本", value = VERSION)
                Divider()
                SettingRow(
                    title = "评分说明",
                    hint = "综合分 = 清晰 25% + 曝光 20% + 对比 15% + 色彩 20% + 构图 10% + 时机 10%",
                )
                Divider()
                Box(modifier = Modifier.padding(top = 12.dp)) {
                    Caption(
                        "照片、故事、评分都存在这台设备上。\n" +
                            "只有你自己开了 AI、并且点了「AI 分析这张」时，那一张照片的缩略图会发给你填的接口；" +
                            "不开 AI 就完全不出网。\n" +
                            "本地分数是按像素算的参考值，不是专业评测。",
                    )
                }
            }

            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun FontStepChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = LocalAppColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) c.copper else c.surface2)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            color = if (selected) androidx.compose.ui.graphics.Color.White else c.ink2,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

const val VERSION = "0.2.0.0.m"

/** 字节数转人话：按 1024 进，最多一位小数 */
fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.0f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024) return "%.1f MB".format(mb)
    return "%.2f GB".format(mb / 1024.0)
}
