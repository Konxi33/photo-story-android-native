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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konxi.photostory.AppViewModel
import com.konxi.photostory.data.AiConfig
import com.konxi.photostory.media.AiError
import com.konxi.photostory.ui.AppCard
import com.konxi.photostory.ui.Caption
import com.konxi.photostory.ui.Dim
import com.konxi.photostory.ui.Divider
import com.konxi.photostory.ui.LocalAppColors
import com.konxi.photostory.ui.PrimaryButton
import com.konxi.photostory.ui.SecondaryButton
import com.konxi.photostory.ui.SectionTitle
import com.konxi.photostory.ui.SettingRow
import com.konxi.photostory.ui.TopBar
import kotlinx.coroutines.launch

/**
 * AI 配置：地址 / 模型 / Key，加一个「测试连接」。
 *
 * 为什么把 Key 藏在密码框里：用户截图发群里问「为什么连不上」时，
 * 明文的 Key 会跟着截图一起漏出去。密码框默认遮挡，需要看才点眼睛。
 *
 * 这里只存不验证格式 —— 各种中转站的 Key 格式五花八门，
 * 与其在本地猜正则，不如让「测试连接」直接问服务器。
 */
@Composable
fun AiSettingsPage(vm: AppViewModel, onBack: () -> Unit) {
    val c = LocalAppColors.current
    val saved by vm.aiConfig.collectAsState()
    val scope = rememberCoroutineScope()

    var baseUrl by remember(saved) { mutableStateOf(saved.baseUrl) }
    var model by remember(saved) { mutableStateOf(saved.model) }
    var apiKey by remember(saved) { mutableStateOf(saved.apiKey) }
    var showKey by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    val dirty = baseUrl != saved.baseUrl || model != saved.model || apiKey != saved.apiKey
    val canAct = baseUrl.isNotBlank() && model.isNotBlank() && apiKey.isNotBlank()

    fun save() {
        vm.saveAiConfig(
            saved.copy(
                baseUrl = baseUrl.trim(),
                model = model.trim(),
                // Key 不做 trim：有的网关末尾带不可见字符，一去就 401
                apiKey = apiKey,
            ),
        )
        result = true to "已保存"
    }

    Column(modifier = Modifier.fillMaxSize().background(c.paper)) {
        TopBar(title = "AI 写作与评分", subtitle = if (saved.configured) "已配置" else "未配置", onBack = onBack)
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            SectionTitle("接口")
            AppCard {
                Caption(
                    "任何 OpenAI 兼容接口都行：官方、中转站、局域网自建。\n" +
                        "只填域名或只填到 /v1 都可以，剩下的路径会自动补全。",
                )
                Spacer(Modifier.height(14.dp))
                LabeledField(
                    label = "接口地址",
                    value = baseUrl,
                    placeholder = AiConfig.DEFAULT_BASE_URL,
                    keyboardType = KeyboardType.Uri,
                    onChange = { baseUrl = it; result = null },
                )
                Spacer(Modifier.height(12.dp))
                LabeledField(
                    label = "模型名",
                    value = model,
                    placeholder = AiConfig.DEFAULT_MODEL,
                    onChange = { model = it; result = null },
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "实际请求 " + AiConfig.endpoint(baseUrl.ifBlank { AiConfig.DEFAULT_BASE_URL }),
                    color = c.ink3,
                    fontSize = 10.5.sp,
                    maxLines = 2,
                )
                Spacer(Modifier.height(12.dp))
                LabeledField(
                    label = "API Key",
                    value = apiKey,
                    placeholder = "sk-…",
                    keyboardType = KeyboardType.Password,
                    obscure = !showKey,
                    imeAction = ImeAction.Done,
                    onChange = { apiKey = it; result = null },
                    trailing = {
                        Text(
                            text = if (showKey) "隐藏" else "显示",
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { showKey = !showKey }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            color = c.copper,
                            fontSize = 11.5.sp,
                        )
                    },
                )

                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton(
                        text = "测试连接",
                        modifier = Modifier.weight(1f),
                        enabled = canAct,
                        loading = testing,
                        onClick = {
                            testing = true
                            result = null
                            scope.launch {
                                try {
                                    val reply = vm.testAi(
                                        saved.copy(
                                            baseUrl = baseUrl.trim(),
                                            model = model.trim(),
                                            apiKey = apiKey,
                                        ),
                                    )
                                    result = true to "连接成功，模型回复：${reply.ifBlank { "（空）" }}"
                                } catch (e: AiError) {
                                    result = false to describe(e)
                                } catch (e: Exception) {
                                    result = false to (e.message ?: "未知错误")
                                } finally {
                                    testing = false
                                }
                            }
                        },
                    )
                    SecondaryButton(
                        text = if (dirty) "保存" else "已保存",
                        modifier = Modifier.weight(1f),
                        enabled = canAct && dirty,
                        onClick = { save() },
                    )
                }
                result?.let { (ok, text) ->
                    Spacer(Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Dim.rSm))
                            .background(if (ok) c.good.copy(alpha = 0.1f) else c.bad.copy(alpha = 0.1f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = text,
                            color = if (ok) c.good else c.bad,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                        )
                    }
                }
            }

            SectionTitle("用在哪")
            AppCard {
                SettingRow(
                    title = "看图写标题与故事",
                    hint = "在项目里点开一张照片，点「AI 分析」",
                )
                Divider()
                SettingRow(
                    title = "按画面质量打分",
                    hint = "AI 分与本地分同口径：构图 0.25 / 光线 0.20 / 色彩 0.15 / 主体 0.20 / 时机 0.10 / 技术 0.10",
                )
                Divider()
                SettingRow(
                    title = "不支持图片的模型",
                    hint = "会自动降级成纯文本建议，标题与故事仍可用，分数是通用参考值",
                )
            }

            SectionTitle("隐私")
            AppCard {
                Caption(
                    "照片会以缩到长边 1280 的 JPEG 发给你填的这个接口 —— 这是「让模型看图」" +
                        "绕不开的一步，发之前请确认你信任这个服务方。\n\n" +
                        "Key 只存在本机，不进数据库、不进备份文件，导出备份不会带出去。",
                )
            }

            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun LabeledField(
    label: String,
    value: String,
    placeholder: String,
    onChange: (String) -> Unit,
    keyboardType: KeyboardType = KeyboardType.Text,
    obscure: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = LocalAppColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(text = label, color = c.ink2, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(placeholder, color = c.ink3, fontSize = 13.sp) },
            textStyle = androidx.compose.ui.text.TextStyle(color = c.ink, fontSize = 13.5.sp),
            singleLine = true,
            shape = RoundedCornerShape(Dim.rSm),
            trailingIcon = trailing,
            visualTransformation = if (obscure) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = c.copper,
                unfocusedBorderColor = c.line,
                focusedContainerColor = c.surface,
                unfocusedContainerColor = c.surface,
                cursorColor = c.copper,
            ),
        )
    }
}

/** 把错误码翻成人话：用户看到的应该是「该做什么」，不是「HTTP 401」 */
private fun describe(error: AiError): String = when (error.code) {
    "NO_KEY" -> "还没填 Key"
    "TIMEOUT" -> "请求超时。可能网络慢，或这个模型不支持图片、卡在生成上"
    "NETWORK" -> "连不上服务器。检查网络，或地址是否写错（要带 http:// 或 https://）"
    "HTTP_401", "HTTP_403" -> "Key 不对或没有权限（${error.code}）"
    "HTTP_404" -> "地址或模型名不对，服务器找不到（404）"
    "HTTP_429" -> "请求太频繁或额度用完了（429）"
    "PARSE" -> "模型回复的内容读不懂，可能不是兼容 OpenAI 的接口"
    "EMPTY" -> "模型没有返回内容"
    else -> error.message ?: "请求失败（${error.code}）"
}
