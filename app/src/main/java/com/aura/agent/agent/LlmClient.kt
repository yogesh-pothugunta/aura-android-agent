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
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun decideNextAction(
        goal: String,
        mode: AgentMode,
        screen: ParsedScreen,
        history: List<String>,
        memoryScratchpad: String,
        settings: AuraSettings
    ): Result<AgentAction> = withContext(Dispatchers.IO) {
        val systemPrompt = buildSystemPrompt(mode)
        val userPrompt = buildUserPrompt(goal, screen, history, memoryScratchpad)

        // 1. Primary: Google Gemini Free API
        if (settings.geminiApiKey.isNotBlank()) {
            val geminiRes = callGemini(settings.geminiApiKey.trim(), settings.geminiModel.trim(), systemPrompt, userPrompt)
            if (geminiRes.isSuccess) return@withContext geminiRes
            // If Gemini fails (e.g. 429 rate limit) and fallback key exists, seamlessly fall through!
            if (settings.fallbackApiKey.isBlank()) return@withContext geminiRes
        }

        // 2. Fallback: OpenAI-compatible free API (Groq / OpenRouter)
        if (settings.fallbackApiKey.isNotBlank()) {
            return@withContext callOpenAiCompatible(
                baseUrl = settings.fallbackBaseUrl.trimEnd('/'),
                apiKey = settings.fallbackApiKey.trim(),
                model = settings.fallbackModel.trim(),
                systemPrompt = systemPrompt,
                userPrompt = userPrompt
            )
        }

        Result.failure(
            IllegalStateException("Add your free Gemini API key (or Groq fallback key) in Settings first.")
        )
    }

    private fun buildSystemPrompt(mode: AgentMode): String = """
        You are Aura, a precision Android OS-level AI agent.
        Mode: ${mode.name} (${if (mode == AgentMode.GUIDE) "GUIDE the user visually with highlight without tapping final actions" else "EXECUTE actions step-by-step on the user's behalf"}).

        Respond with ONLY ONE valid JSON object (no markdown fences, no extra prose).
        Allowed actions:
        - {"type":"open_app","packageName":"Swiggy or package id","reason":"Opening Swiggy"}
        - {"type":"tap","nodeId":12,"reason":"Tap Search bar"}
        - {"type":"type_text","nodeId":12,"text":"Biryani","reason":"Type search query"}
        - {"type":"scroll","direction":"down","reason":"Compare more restaurants"}
        - {"type":"highlight","nodeId":12,"reason":"Tap here to enable Dark Mode"}
        - {"type":"back","reason":"Close popup or go back"}
        - {"type":"home","reason":"Return to home screen"}
        - {"type":"handoff_to_user","reason":"Reached payment/checkout screen — please complete payment safely."}
        - {"type":"ask_user","reason":"Do you prefer Full plate or Single plate?"}
        - {"type":"done","reason":"Completed the requested task."}

        Optional field: "memoryUpdate" (short string) to remember ratings/prices/items while scrolling (e.g. "Best so far: Spice Hub 4.6★").

        CRITICAL SAFETY RULES:
        1. NEVER tap Pay, Place Order, Checkout confirmation, UPI PIN, Send Money, or irreversible Delete buttons. Always return "handoff_to_user".
        2. Dismiss harmless popups (Skip, Later, Close, Not Now) automatically.
        3. In GUIDE mode, prefer "highlight" on the target element once it is visible.
        4. If an app is not open yet, use "open_app" first.
    """.trimIndent()

    private fun buildUserPrompt(
        goal: String,
        screen: ParsedScreen,
        history: List<String>,
        memory: String
    ): String {
        val recentHistory = if (history.isEmpty()) "None" else history.takeLast(6).joinToString("\n")
        return """
            USER GOAL: $goal
            CURRENT APP: ${screen.packageName.ifBlank { "unknown" }}
            MEMORY SCRATCHPAD: ${memory.ifBlank { "empty" }}
            RECENT STEPS:
            $recentHistory

            UI TREE JSON (id, t=text, d=desc, v=viewId, c=class, xy=center, f=flags[K=click,E=edit,S=scroll,P=pass]):
            ${screen.compactJson}
        """.trimIndent()
    }

    private fun callGemini(
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String
    ): Result<AgentAction> = runCatching {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val bodyJson = JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
            })
            put("contents", JSONArray().put(
                JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))
                }
            ))
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.15)
                put("responseMimeType", "application/json")
            })
        }

        val request = Request.Builder()
            .url(url)
            .post(bodyJson.toString().toRequestBody(jsonMedia))
            .build()

        client.newCall(request).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Gemini HTTP ${resp.code}: ${raw.take(180)}")
            }
            val root = JSONObject(raw)
            val text = root
                .getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
            parseActionJson(text)
        }
    }

    private fun callOpenAiCompatible(
        baseUrl: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String
    ): Result<AgentAction> = runCatching {
        val url = "$baseUrl/chat/completions"
        val bodyJson = JSONObject().apply {
            put("model", model)
            put("temperature", 0.15)
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", systemPrompt))
                put(JSONObject().put("role", "user").put("content", userPrompt))
            })
        }

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $apiKey")
            .post(bodyJson.toString().toRequestBody(jsonMedia))
            .build()

        client.newCall(request).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Fallback HTTP ${resp.code}: ${raw.take(180)}")
            }
            val text = JSONObject(raw)
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
            parseActionJson(text)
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
            memoryUpdate = obj.optString("memoryUpdate").takeIf { it.isNotBlank() }
        )
    }
}
