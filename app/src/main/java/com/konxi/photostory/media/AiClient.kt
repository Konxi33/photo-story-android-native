package com.konxi.photostory.media

import android.util.Base64
import com.konxi.photostory.data.AiConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import kotlin.math.round

/** AI 调用失败：code 用于界面分类（NO_KEY / NETWORK / HTTP_4xx / HTTP_5xx / TIMEOUT / PARSE / EMPTY） */
class AiError(val code: String, message: String, val retryable: Boolean = true) : Exception(message)

/** 一次分析的产物。分数为 0..100，缺失时用 -1.0 表示「模型没给」。 */
data class AiAnalysis(
    val title: String,
    val story: String,
    val tags: List<String>,
    val mood: String,
    val whyGood: List<String>,
    val improve: List<String>,
    val advice: List<String>,
    val overall: Double,
    val composition: Double,
    val lighting: Double,
    val color: Double,
    val subject: Double,
    val timing: Double,
    val technique: Double,
)

/**
 * 大模型客户端：只用 HttpURLConnection + org.json，不引第三方网络库。
 *
 * 为什么不用 OkHttp：APK 里每多一个 jar 就多一套混淆规则和崩溃面，而我们一次
 * 只发一个请求、一个响应，HttpURLConnection 完全够用。代价是所有超时、重试、
 * 错误分类都得自己写 —— 下面那些分支就是这些代价。
 *
 * 三条铁律：
 * ① apiKey 只出现在请求头里，绝不进异常消息、日志、toString；
 * ② 兼容网关五花八门，400 时按响应体特征降级重试，而不是一上来就要求用户换服务；
 * ③ 主线程不能碰网络，所有对外方法都是 suspend + Dispatchers.IO。
 */
object AiClient {

    private const val CONNECT_TIMEOUT_MS = 20_000
    private const val READ_TIMEOUT_MS = 120_000
    private const val MAX_RESPONSE_BYTES = 256 * 1024
    private const val MAX_ATTEMPTS = 3

    private const val TEST_PROMPT = "只回复两个字：可用"

    // 权重：与本地 Scorer 以及提示词里给模型的算分口径保持完全一致
    private const val W_COMPOSITION = 0.25
    private const val W_LIGHTING = 0.20
    private const val W_COLOR = 0.15
    private const val W_SUBJECT = 0.20
    private const val W_TIMING = 0.10
    private const val W_TECHNIQUE = 0.10

    private const val SYSTEM_PROMPT =
        "你是一位给摄影画册写图注的编辑。看一张照片，给出：一个标题、一段正文、" +
            "3-6 个标签、几条具体到画面细节的判断。\n" +
            "要求：\n" +
            "①全部中文、中文标点；\n" +
            "②标题 2-12 字，是给画面里最具体的那件东西或那一格时间起名，不能是「人」「车」" +
            "「风景」这类通用类别词，不许写成完整句子，不许用「A—B」破折号模板，不加引号书名号；\n" +
            "③正文 60-140 字，先写这张照片里别人最容易漏掉的那个细节，再围绕它组织，" +
            "不要以「这张照片」「画面中」开头，不要写成「描述画面→抒情→升华」三段式，" +
            "至少一句不超过 8 字，全篇比喻最多一处，结尾停在一个具体物件或动作上，" +
            "不许用抽象名词或金句收尾；\n" +
            "④判断必须能被画面验证（位置、光比、颜色、瞬间），禁止「构图很好」「光影很美」" +
            "这类空话；\n" +
            "⑤照片普通就写普通，不要硬夸。"

    private const val USER_INSTRUCTION =
        "请只输出一个 JSON 对象，不要输出 Markdown 代码块、不要输出任何解释。字段如下：\n" +
            "{\n" +
            "  \"title\": \"\",\n" +
            "  \"story\": \"\",\n" +
            "  \"tags\": [\"\", \"\"],\n" +
            "  \"mood\": \"\",\n" +
            "  \"whyGood\": [\"\", \"\"],\n" +
            "  \"improve\": [\"\"],\n" +
            "  \"scoreAdvice\": [\"\", \"\"],\n" +
            "  \"score\": {\n" +
            "    \"overall\": 82.5,\n" +
            "    \"breakdown\": {\n" +
            "      \"composition\": 85.0,\n" +
            "      \"lighting\": 80.0,\n" +
            "      \"color\": 83.0,\n" +
            "      \"subject\": 82.0,\n" +
            "      \"timing\": 79.0,\n" +
            "      \"technique\": 84.0\n" +
            "    }\n" +
            "  }\n" +
            "}\n" +
            "说明：\n" +
            "1. overall 必须按权重算：构图 0.25、光线 0.20、色彩 0.15、主体 0.20、时机 0.10、" +
            "技术 0.10，等于 breakdown 六项的加权和。\n" +
            "2. 分数按国际赛事标准校准：95+ 几乎不出现；88-94 优秀；78-87 成熟好片；" +
            "65-77 日常记录；低于 65 有硬问题。\n" +
            "3. 暗调夜景不要因为「背景黑」扣分；高调雪景不要因为「整体亮」扣分。\n" +
            "4. tags 3-6 个，whyGood / improve / scoreAdvice 每条一句、能落到画面细节。"

    private const val NO_IMAGE_NOTE = "（本模型不支持图片，请按常见构图给出通用建议）"

    /** 测试连通性：发一句极短的问候，返回模型回的内容（截断到 60 字） */
    suspend fun test(config: AiConfig): String = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("model", config.model)
            put("max_tokens", 16)
            put("messages", JSONArray().put(
                JSONObject().put("role", "user").put("content", TEST_PROMPT),
            ))
        }.toString().toByteArray(Charsets.UTF_8)

        val response = post(config, body)
        if (response.code !in 200..299) throw httpError(response, config.apiKey)
        val content = extractContent(response.body, config.apiKey)
        if (content.isBlank()) {
            throw AiError(
                "EMPTY",
                "模型返回了空内容" + snippet(response.body, config.apiKey),
                retryable = true,
            )
        }
        content.take(60)
    }

    /**
     * 分析一张照片。jpegBytes 是已经编码好的 JPEG（调用方负责缩放到长边 <= 1024）。
     * 内部在 withContext(Dispatchers.IO) 里跑，不阻塞主线程。
     */
    suspend fun analyze(
        config: AiConfig,
        jpegBytes: ByteArray,
        userDescription: String? = null,
    ): AiAnalysis = withContext(Dispatchers.IO) {
        val base64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val userText = buildUserText(userDescription)

        val json = requestWithFallback(config, base64, userText)
        parseAnalysis(json)
    }

    // ---------------------------------------------------------------- 请求

    /**
     * 按响应体的特征逐级降级，最多 [MAX_ATTEMPTS] 次：
     * 1) response_format + 图片数组（标准视觉模型）
     * 2) 去掉 response_format（只支持 JSON 自由输出的网关）
     * 3) 用户内容拼成纯字符串（只认纯文本的模型）
     */
    private fun requestWithFallback(config: AiConfig, base64: String, userText: String): JSONObject {
        var useJsonMode = true
        var useVision = true
        var lastError: AiError? = null

        repeat(MAX_ATTEMPTS) {
            val body = buildAnalyzeBody(config, base64, userText, useJsonMode, useVision)
            // 网络 / 超时错误重试也没有意义（同一张图再发一次还是同样失败），由 post 直接抛
            val response = post(config, body)

            if (response.code in 200..299) {
                return parseJsonObject(extractContent(response.body, config.apiKey), config.apiKey)
            }

            val error = httpError(response, config.apiKey)
            lastError = error
            if (response.code != 400) throw error

            val lower = response.body.lowercase()
            val next = when {
                useJsonMode && lower.contains("response_format") -> {
                    useJsonMode = false
                    true
                }
                useVision && looksLikeVisionUnsupported(lower) -> {
                    useVision = false
                    useJsonMode = false
                    true
                }
                else -> false
            }
            if (!next) throw error
        }
        throw lastError ?: AiError("HTTP_4xx", "请求失败")
    }

    private fun buildAnalyzeBody(
        config: AiConfig,
        base64: String,
        userText: String,
        useJsonMode: Boolean,
        useVision: Boolean,
    ): ByteArray {
        val userMessage = if (useVision) {
            val textPart = JSONObject().put("type", "text").put("text", userText)
            val imagePart = JSONObject().put("type", "image_url").put(
                "image_url",
                JSONObject()
                    .put("url", "data:image/jpeg;base64,$base64")
                    .put("detail", "high"),
            )
            JSONObject().put("role", "user").put(
                "content",
                JSONArray().put(textPart).put(imagePart),
            )
        } else {
            JSONObject().put("role", "user").put("content", userText + "\n\n" + NO_IMAGE_NOTE)
        }

        return JSONObject().apply {
            put("model", config.model)
            put("temperature", config.temperature)
            put("max_tokens", config.maxTokens)
            if (useJsonMode) {
                put("response_format", JSONObject().put("type", "json_object"))
            }
            put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", SYSTEM_PROMPT))
                .put(userMessage))
        }.toString().toByteArray(Charsets.UTF_8)
    }

    private fun buildUserText(userDescription: String?): String {
        val desc = userDescription?.trim().orEmpty()
        return if (desc.isEmpty()) USER_INSTRUCTION else "$USER_INSTRUCTION\n\n用户的说明：$desc"
    }

    private class HttpResult(val code: Int, val body: String)

    private fun post(config: AiConfig, body: ByteArray): HttpResult {
        if (config.baseUrl.isBlank()) {
            throw AiError("NO_KEY", "还没有填写 API 地址，请到「我的 → AI 分析」里填写")
        }
        val endpoint = AiConfig.endpoint(config.baseUrl)
        // 用户经常只填 api.deepseek.com/v1，少了协议头；这里补上，别让他对着「网络不通」发呆
        val url = if (endpoint.startsWith("http://") || endpoint.startsWith("https://")) {
            endpoint
        } else {
            "https://$endpoint"
        }
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                doInput = true
                instanceFollowRedirects = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Authorization", "Bearer ${config.apiKey}")
                setRequestProperty("Accept", "application/json")
                // 长度已知就先声明，避免整个 body 在内存里再复制一份（视觉请求带 base64，能到几 MB）
                setFixedLengthStreamingMode(body.size)
            }
            conn.outputStream.use { it.write(body) }

            val code = conn.responseCode
            val stream: InputStream? = if (code in 200..299) conn.inputStream else conn.errorStream
            return HttpResult(code, readLimited(stream))
        } catch (e: SocketTimeoutException) {
            throw AiError("TIMEOUT", "请求超时，请稍后重试或换一个网络", retryable = true)
        } catch (e: AiError) {
            throw e
        } catch (e: IOException) {
            throw AiError("NETWORK", "网络不通，请检查手机网络", retryable = true)
        } catch (e: Exception) {
            throw AiError("NETWORK", "网络不通，请检查手机网络", retryable = true)
        } finally {
            conn?.disconnect()
        }
    }

    /** 只认 400 里的这几种说法：图片/多模态/内容数组不被支持 */
    private fun looksLikeVisionUnsupported(lower: String): Boolean {
        if (!lower.contains("image") && !lower.contains("vision")) {
            // 只有明确点到 content 数组形状时才认，避免把「content 不能为空」也当成不支持图片
            return lower.contains("content") &&
                (lower.contains("array") || lower.contains("list") || lower.contains("must be a string"))
        }
        return true
    }

    private fun httpError(response: HttpResult, apiKey: String): AiError {
        // 响应体可能很长，只留前 300 字；万一网关把 key 回显进来也一并抹掉
        val detail = snippet(response.body, apiKey)
        return when {
            response.code == 401 || response.code == 403 -> AiError(
                "NO_KEY",
                "API Key 无效或没有权限，请到「我的 → AI 分析」里重新填写$detail",
                retryable = false,
            )
            response.code in 500..599 -> AiError(
                "HTTP_5xx",
                "服务端出错了（HTTP ${response.code}）$detail",
                retryable = true,
            )
            response.code in 400..499 -> AiError(
                "HTTP_4xx",
                "请求被拒绝（HTTP ${response.code}）$detail",
                retryable = false,
            )
            else -> AiError(
                "NETWORK",
                "网络不通，请检查手机网络（HTTP ${response.code}）$detail",
                retryable = true,
            )
        }
    }

    private fun readLimited(input: InputStream?, max: Int = MAX_RESPONSE_BYTES): String {
        if (input == null) return ""
        input.use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8 * 1024)
            var total = 0
            while (total < max) {
                val n = stream.read(buf)
                if (n < 0) break
                val room = max - total
                val take = if (n <= room) n else room
                out.write(buf, 0, take)
                total += take
            }
            return String(out.toByteArray(), Charsets.UTF_8)
        }
    }

    // ---------------------------------------------------------------- 解析

    private fun extractContent(body: String, apiKey: String): String {
        val json = try {
            JSONObject(body)
        } catch (e: Exception) {
            throw AiError(
                "PARSE",
                "服务端返回的不是 JSON：${truncate(redact(body, apiKey), 200)}",
                retryable = false,
            )
        }
        val error = json.optJSONObject("error")
        if (error != null) {
            val msg = error.optString("message").ifBlank { error.toString() }
            throw AiError("HTTP_4xx", "服务端返回错误：${truncate(redact(msg, apiKey), 300)}", retryable = false)
        }
        val choices = json.optJSONArray("choices")
            ?: throw AiError(
                "EMPTY",
                "服务端没有返回 choices：${truncate(redact(body, apiKey), 200)}",
                retryable = true,
            )
        if (choices.length() == 0) {
            throw AiError("EMPTY", "服务端没有返回任何结果", retryable = true)
        }
        val message = choices.optJSONObject(0)?.optJSONObject("message")
            ?: throw AiError("EMPTY", "服务端返回的结果里没有 message", retryable = true)
        return message.optString("content", "")
    }

    private fun parseJsonObject(content: String, apiKey: String): JSONObject {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) {
            throw AiError("EMPTY", "模型返回了空内容", retryable = true)
        }
        // 1) 干净 JSON 2) 去掉 ```json 围栏 3) 粗暴截首尾大括号
        runCatching { return JSONObject(trimmed) }
        val unfenced = trimmed
            .removePrefix("```json").removePrefix("```JSON").removePrefix("```")
            .removeSuffix("```")
            .trim()
        runCatching { return JSONObject(unfenced) }
        val start = unfenced.indexOf('{')
        val end = unfenced.lastIndexOf('}')
        if (start in 0 until end) {
            runCatching { return JSONObject(unfenced.substring(start, end + 1)) }
        }
        throw AiError(
            "PARSE",
            "模型返回的内容不是 JSON：${truncate(redact(trimmed, apiKey), 200)}",
            retryable = true,
        )
    }

    private fun parseAnalysis(json: JSONObject): AiAnalysis {
        val score = json.optJSONObject("score")
        val breakdown = score?.optJSONObject("breakdown")

        val composition = readScore(breakdown, "composition")
        val lighting = readScore(breakdown, "lighting")
        val color = readScore(breakdown, "color")
        val subject = readScore(breakdown, "subject")
        val timing = readScore(breakdown, "timing")
        val technique = readScore(breakdown, "technique")

        var overall = readScore(score, "overall")
        // 模型经常漏 overall：六项都在就自己按权重补，口径与提示词、本地评分一致
        if (overall < 0 &&
            composition >= 0 && lighting >= 0 && color >= 0 &&
            subject >= 0 && timing >= 0 && technique >= 0
        ) {
            overall = round1(
                composition * W_COMPOSITION +
                    lighting * W_LIGHTING +
                    color * W_COLOR +
                    subject * W_SUBJECT +
                    timing * W_TIMING +
                    technique * W_TECHNIQUE,
            )
        }

        val advice = stringList(json, "scoreAdvice", 4)
            .ifEmpty { stringList(json, "advice", 4) }

        return AiAnalysis(
            title = text(json, "title").trim().take(20),
            story = text(json, "story").trim(),
            tags = stringList(json, "tags", 6),
            mood = text(json, "mood").trim(),
            whyGood = stringList(json, "whyGood", 4),
            improve = stringList(json, "improve", 4),
            advice = advice,
            overall = overall,
            composition = composition,
            lighting = lighting,
            color = color,
            subject = subject,
            timing = timing,
            technique = technique,
        )
    }

    private fun text(o: JSONObject, name: String): String {
        val raw = o.opt(name) ?: return ""
        if (raw === JSONObject.NULL) return ""
        return if (raw is String) raw else ""
    }

    private fun readScore(o: JSONObject?, name: String): Double {
        if (o == null) return -1.0
        val raw = o.opt(name) ?: return -1.0
        if (raw === JSONObject.NULL) return -1.0
        val value = when (raw) {
            is Number -> raw.toDouble()
            is String -> raw.trim().toDoubleOrNull() ?: return -1.0
            else -> return -1.0
        }
        if (value.isNaN() || value.isInfinite()) return -1.0
        if (value < 0.0 || value > 100.0) return -1.0
        return value
    }

    /** 取数组里的前 [limit] 条非空字符串；数字会被转成字符串 */
    private fun stringList(o: JSONObject, name: String, limit: Int): List<String> {
        val arr = o.optJSONArray(name) ?: return emptyList()
        val out = ArrayList<String>(limit)
        for (i in 0 until arr.length()) {
            if (out.size >= limit) break
            val item = arr.opt(i)
            val s = when (item) {
                is String -> item.trim()
                is Number -> item.toString()
                else -> ""
            }
            if (s.isNotEmpty()) out += s
        }
        return out
    }

    private fun round1(n: Double): Double = round(n * 10.0) / 10.0

    private fun truncate(s: String, max: Int): String = if (s.length <= max) s else s.take(max) + "…"

    private fun snippet(body: String, apiKey: String): String = if (body.isBlank()) "" else
        "；服务端说：${truncate(redact(body.trim(), apiKey), 300)}"

    /** 兜底：万一网关把 Authorization 回显进错误体，也要抹掉 */
    private fun redact(text: String, apiKey: String): String {
        var out = text
        if (apiKey.length >= 8) out = out.replace(apiKey, "***")
        return out
    }
}
