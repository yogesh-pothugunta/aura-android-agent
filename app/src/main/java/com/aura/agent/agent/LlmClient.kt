package com.aura.agent.agent

import com.aura.agent.model.AgentAction
import com.aura.agent.model.AgentMode
import com.aura.agent.model.AuraSettings
import com.aura.agent.model.ParsedScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class LlmClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(28, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    /**
     * Quick connection test triggered from Settings so the user immediately sees
     * whether their Gemini / OpenRouter / Groq key works.
     */
    suspend fun testConnection(settings: AuraSettings): Result<String> = withContext(Dispatchers.IO) {
        val gKey = settings.geminiApiKey.trim()
        val fKey = settings.fallbackApiKey.trim()

        if (gKey.isNotBlank()) {
            val candidates = listOf(
                settings.geminiModel.trim().ifBlank { "gemini-3.5-flash-lite" },
                "gemini-3.5-flash-lite",
                "gemini-2.5-flash-lite",
                "gemini-flash-latest"
            ).distinct()
            for (m in candidates) {
                val res = callGeminiRaw(
                    apiKey = gKey,
                    model = m,
                    systemPrompt = "Reply with JSON: {\"ok\":true}",
                    userPrompt = "Ping",
                    screenshotBase64 = null
                )
                if (res.isSuccess) return@withContext Result.success("Gemini connected OK ($m)")
            }
            if (fKey.isBlank()) return@withContext Result.failure(Exception("All Gemini models failed. Try gemini-3.5-flash-lite or check API key."))
        }

        if (fKey.isNotBlank()) {
            val (baseUrl, model) = resolveOpenAiCompatibleEndpoint(fKey, settings)
            val res = callOpenAiCompatibleRaw(
                baseUrl = baseUrl,
                apiKey = fKey,
                model = model,
                systemPrompt = "Reply with JSON: {\"ok\":true}",
                userPrompt = "Ping"
            )
            if (res.isSuccess) return@withContext Result.success("Fallback connected OK ($model)")
            return@withContext Result.failure(res.exceptionOrNull() ?: Exception("Fallback test failed"))
        }

        Result.failure(IllegalStateException("Enter at least one API key first."))
    }

    suspend fun decideNextAction(
        goal: String,
        mode: AgentMode,
        screen: ParsedScreen,
        history: List<String>,
        memoryScratchpad: String,
        recoveryHint: String?,
        screenshotBase64: String?,
        settings: AuraSettings
    ): Result<AgentAction> = withContext(Dispatchers.IO) {
        val systemPrompt = buildSystemPrompt(mode)
        val userPrompt = buildUserPrompt(goal, screen, history, memoryScratchpad, recoveryHint)

        val gKey = settings.geminiApiKey.trim()
        val fKey = settings.fallbackApiKey.trim()
        val errors = mutableListOf<String>()

        // 1. Primary: Google Gemini Flash (auto-tries live fast models — never deprecated 2.0-flash!)
        if (gKey.isNotBlank()) {
            val modelCandidates = listOf(
                settings.geminiModel.trim().ifBlank { "gemini-3.5-flash-lite" },
                "gemini-3.5-flash-lite",
                "gemini-2.5-flash-lite",
                "gemini-flash-latest"
            ).distinct()

            for (model in modelCandidates) {
                val res = callGeminiRaw(gKey, model, systemPrompt, userPrompt, screenshotBase64)
                if (res.isSuccess) {
                    val parsed = runCatching { parseActionJson(res.getOrThrow()) }
                    if (parsed.isSuccess) return@withContext parsed
                    errors.add("Gemini parse error: ${parsed.exceptionOrNull()?.message}")
                } else {
                    errors.add("Gemini($model): ${res.exceptionOrNull()?.message}")
                }
            }
        }

        // 2. Fallback: OpenRouter / Groq (auto-detected from API key prefix!)
        if (fKey.isNotBlank()) {
            val (baseUrl, model) = resolveOpenAiCompatibleEndpoint(fKey, settings)
            val res = callOpenAiCompatibleRaw(baseUrl, fKey, model, systemPrompt, userPrompt)
            if (res.isSuccess) {
                val parsed = runCatching { parseActionJson(res.getOrThrow()) }
                if (parsed.isSuccess) return@withContext parsed
                errors.add("Fallback parse error: ${parsed.exceptionOrNull()?.message}")
            } else {
                errors.add("Fallback($model): ${res.exceptionOrNull()?.message}")
            }
        }

        val message = if (errors.isEmpty()) {
            "Add your free Gemini or OpenRouter API key in Setup tab."
        } else {
            errors.joinToString(" | ").take(260)
        }
        Result.failure(IllegalStateException(message))
    }

    /**
     * Automatically fixes the #1 user mistake: pasting an OpenRouter key (sk-or-...)
     * while the default URL was pointing at Groq (api.groq.com).
     */
    private fun resolveOpenAiCompatibleEndpoint(apiKey: String, settings: AuraSettings): Pair<String, String> {
        val customUrl = settings.fallbackBaseUrl.trim().trimEnd('/')
        val customModel = settings.fallbackModel.trim()

        return when {
            apiKey.startsWith("sk-or-") -> {
                val url = if (customUrl.contains("openrouter", ignoreCase = true)) customUrl else "https://openrouter.ai/api/v1"
                val model = when {
                    customModel.isBlank() || customModel.contains("llama-3.3-70b-instruct:free") || customModel.contains("llama-3.3-70b-versatile") -> "openrouter/free"
                    else -> customModel
                }
                url to model
            }
            apiKey.startsWith("gsk_") -> {
                val url = if (customUrl.contains("groq", ignoreCase = true)) customUrl else "https://api.groq.com/openai/v1"
                val model = customModel.ifBlank { "llama-3.3-70b-versatile" }
                url to model
            }
            else -> {
                val url = customUrl.ifBlank { "https://openrouter.ai/api/v1" }
                val model = customModel.ifBlank { "openrouter/free" }
                url to model
            }
        }
    }

    private fun buildSystemPrompt(mode: AgentMode): String = """
        You are Aura, a fast, accurate Android OS AI Agent.
        Mode: ${mode.name} (${if (mode == AgentMode.GUIDE) "Show user where to tap with highlight" else "Execute actions directly"}).

        Output ONLY a single JSON object. No markdown, no prose.
        Actions:
        - {"type":"open_app","packageName":"youtube|swiggy|zomato|whatsapp|chrome|settings|maps|spotify","reason":"Opening app"}
        - {"type":"tap","nodeId":12,"reason":"Tap Play/Search/Button"}
        - {"type":"type_text","nodeId":12,"text":"query","submit":true,"reason":"Search query"}
        - {"type":"scroll","direction":"down","reason":"Find more items"}
        - {"type":"highlight","nodeId":12,"reason":"Tap here"}
        - {"type":"back","reason":"Close popup / go back"}
        - {"type":"home","reason":"Go home"}
        - {"type":"handoff_to_user","reason":"Reached payment/checkout — please pay yourself."}
        - {"type":"done","reason":"Task complete!"}

        Optional: "memoryUpdate":"short note" (e.g. best rating seen while scrolling).

        RULES:
        1. If the user wants to search inside YouTube, Swiggy, Amazon, Maps, etc., tap Search first, then use "type_text" with "submit":true so it presses Search automatically.
        2. After search results appear, ALWAYS tap the matching result/video/product to actually play or open it — do NOT stop after only opening the app.
        3. Dismiss Skip/Later/Allow/Close popups immediately.
        4. NEVER tap Pay, Place Order, UPI PIN, Send Money, or Delete Account — always return "handoff_to_user".
        5. In GUIDE mode, return "highlight" once the target button is visible.
    """.trimIndent()

    private fun buildUserPrompt(
        goal: String,
        screen: ParsedScreen,
        history: List<String>,
        memory: String,
        recoveryHint: String?
    ): String {
        val recent = if (history.isEmpty()) "None" else history.takeLast(5).joinToString(" | ")
        val hintLine = if (!recoveryHint.isNullOrBlank()) "\nRECOVERY: $recoveryHint" else ""
        return """
            GOAL: $goal
            APP: ${screen.packageName.ifBlank { "unknown" }}
            MEM: ${memory.ifBlank { "-" }}
            HIST: $recent$hintLine
            UI: ${screen.compactJson}
        """.trimIndent()
    }

    private fun callGeminiRaw(
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        screenshotBase64: String?
    ): Result<String> = runCatching {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"

        val parts = JSONArray().apply {
            put(JSONObject().put("text", userPrompt))
            if (!screenshotBase64.isNullOrBlank()) {
                put(JSONObject().put("inline_data", JSONObject().apply {
                    put("mime_type", "image/jpeg")
                    put("data", screenshotBase64)
                }))
            }
        }

        val genConfig = JSONObject().apply {
            put("temperature", 0.1)
            put("maxOutputTokens", 180)
            put("responseMimeType", "application/json")
            // Disable slow chain-of-thought only on 2.5-flash / 3.5-flash so actions fire fast
            if (model.contains("2.5") && !model.contains("lite")) {
                put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
            }
        }

        val bodyJson = JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
            })
            put("contents", JSONArray().put(
                JSONObject().apply {
                    put("role", "user")
                    put("parts", parts)
                }
            ))
            put("generationConfig", genConfig)
        }

        val request = Request.Builder()
            .url(url)
            .post(bodyJson.toString().toRequestBody(jsonMedia))
            .build()

        client.newCall(request).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}: ${raw.take(140)}")
            }
            JSONObject(raw)
                .getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
        }
    }

    private fun callOpenAiCompatibleRaw(
        baseUrl: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String
    ): Result<String> = runCatching {
        val url = "$baseUrl/chat/completions"
        val bodyJson = JSONObject().apply {
            put("model", model)
            put("temperature", 0.1)
            put("max_tokens", 180)
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", systemPrompt))
                put(JSONObject().put("role", "user").put("content", userPrompt))
            })
        }

        val requestBuilder = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $apiKey")
            .post(bodyJson.toString().toRequestBody(jsonMedia))

        if (baseUrl.contains("openrouter", ignoreCase = true)) {
            requestBuilder.addHeader("HTTP-Referer", "https://github.com/yogesh-pothugunta/aura-android-agent")
            requestBuilder.addHeader("X-Title", "Aura Android AI Agent")
        }

        client.newCall(requestBuilder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}: ${raw.take(140)}")
            }
            JSONObject(raw)
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
        }
    }

    private fun parseActionJson(raw: String): AgentAction {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        val slice = if (start >= 0 && end > start) cleaned.substring(start, end + 1) else cleaned
        val obj = JSONObject(slice)
        return AgentAction(
            type = obj.optString("type", "done").lowercase(),
            x = if (obj.has("x") && !obj.isNull("x")) obj.optDouble("x").toFloat() else null,
            y = if (obj.has("y") && !obj.isNull("y")) obj.optDouble("y").toFloat() else null,
            nodeId = if (obj.has("nodeId") && !obj.isNull("nodeId")) obj.optInt("nodeId") else null,
            text = obj.optString("text").takeIf { it.isNotBlank() },
            direction = obj.optString("direction").takeIf { it.isNotBlank() },
            packageName = obj.optString("packageName").takeIf { it.isNotBlank() },
            reason = obj.optString("reason").takeIf { it.isNotBlank() },
            memoryUpdate = obj.optString("memoryUpdate").takeIf { it.isNotBlank() },
            submit = obj.optBoolean("submit", false)
        )
    }
}
