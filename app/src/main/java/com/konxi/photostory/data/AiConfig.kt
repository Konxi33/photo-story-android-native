package com.konxi.photostory.data

import android.content.Context

/**
 * AI 配置：只存 SharedPreferences（不存数据库、不写日志）。
 *
 * 为什么单独存一份而不进 SQLite：备份导出（.psbk）时配置要跟着走会把 API Key
 * 一起泄给别人；放在 SharedPreferences 里，备份逻辑只要不去碰这个文件就安全。
 * 也正因为如此，这里不提供任何把 key 打出来的方法，界面回显只用 [maskKey]。
 */
data class AiConfig(
    val baseUrl: String = DEFAULT_BASE_URL,
    val model: String = DEFAULT_MODEL,
    val apiKey: String = "",
    val temperature: Double = 0.7,
    val maxTokens: Int = 2048,
) {
    /** 三项都填了才算「配置好了」；界面据此决定按钮是否可点 */
    val configured: Boolean
        get() = baseUrl.isNotBlank() && model.isNotBlank() && apiKey.isNotBlank()

    companion object {
        const val DEFAULT_BASE_URL = "https://api.deepseek.com/v1"
        const val DEFAULT_MODEL = "deepseek-chat"

        private const val FILE = "ps-ai"
        private const val KEY_BASE_URL = "baseUrl"
        private const val KEY_MODEL = "model"
        private const val KEY_API_KEY = "apiKey"
        private const val KEY_TEMPERATURE = "temperature"
        private const val KEY_MAX_TOKENS = "maxTokens"

        private val VERSION_SUFFIX = Regex("/v\\d+$")
        private const val CHAT_PATH = "/chat/completions"

        fun load(context: Context): AiConfig {
            val sp = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            val defaults = AiConfig()
            return AiConfig(
                baseUrl = sp.getString(KEY_BASE_URL, defaults.baseUrl) ?: defaults.baseUrl,
                model = sp.getString(KEY_MODEL, defaults.model) ?: defaults.model,
                apiKey = sp.getString(KEY_API_KEY, defaults.apiKey) ?: defaults.apiKey,
                temperature = readDouble(sp, KEY_TEMPERATURE, defaults.temperature),
                maxTokens = readInt(sp, KEY_MAX_TOKENS, defaults.maxTokens),
            )
        }

        /**
         * 温度和 maxTokens 故意按字符串存：SharedPreferences 没有 put(double)，
         * 存 Float 会把 0.7 变成 0.699999988。读的时候两种都认，万一别的版本
         * 写成了 Float/Int 也不会因为类型不匹配抛 ClassCastException。
         */
        private fun readDouble(
            sp: android.content.SharedPreferences,
            key: String,
            fallback: Double,
        ): Double {
            val raw = runCatching { sp.getString(key, null) }.getOrNull()
            if (raw != null) return raw.toDoubleOrNull() ?: fallback
            return runCatching { sp.getFloat(key, fallback.toFloat()).toDouble() }.getOrDefault(fallback)
        }

        private fun readInt(
            sp: android.content.SharedPreferences,
            key: String,
            fallback: Int,
        ): Int {
            val asInt = runCatching { sp.getInt(key, fallback) }.getOrNull()
            if (asInt != null) return asInt
            val raw = runCatching { sp.getString(key, null) }.getOrNull()
            return raw?.toIntOrNull() ?: fallback
        }

        fun save(context: Context, config: AiConfig) {
            context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().apply {
                putString(KEY_BASE_URL, config.baseUrl.trim())
                putString(KEY_MODEL, config.model.trim())
                // Key 原样存，不做 trim：有些网关的 key 末尾带不可见字符，一动就 401
                putString(KEY_API_KEY, config.apiKey)
                putString(KEY_TEMPERATURE, config.temperature.toString())
                putInt(KEY_MAX_TOKENS, config.maxTokens)
            }.apply()
        }

        /** 补全成 .../chat/completions：用户可能只填域名、只填到 /v1、或填了完整地址 */
        fun endpoint(baseUrl: String): String {
            var url = baseUrl.trim()
            while (url.endsWith("/")) url = url.dropLast(1)
            if (url.endsWith(CHAT_PATH)) return url
            // /v1 /v2 /v3 /v4 这类版本段已经写了，只差后面那一截
            if (VERSION_SUFFIX.containsMatchIn(url)) return url + CHAT_PATH
            return "$url/v1$CHAT_PATH"
        }

        /** 形如 sk-a****z，用于界面回显（永不返回完整 key） */
        fun maskKey(key: String): String = when {
            key.isEmpty() -> ""
            key.length > 8 -> key.take(4) + "****" + key.takeLast(2)
            else -> "****"
        }
    }
}
