package com.aura.agent.data

import android.content.Context
import com.aura.agent.model.AgentMode
import com.aura.agent.model.AuraSettings
import com.aura.agent.model.RunRecord
import com.aura.agent.model.SkillRecipe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class AuraStore(context: Context) {

    private val prefs = context.getSharedPreferences("aura_prefs", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AuraSettings> = _settings.asStateFlow()

    private val _runs = MutableStateFlow(loadRuns())
    val runs: StateFlow<List<RunRecord>> = _runs.asStateFlow()

    private val _recipes = MutableStateFlow(loadRecipes())
    val recipes: StateFlow<List<SkillRecipe>> = _recipes.asStateFlow()

    private fun loadSettings(): AuraSettings {
        val modeStr = prefs.getString("default_mode", AgentMode.ACT.name) ?: AgentMode.ACT.name
        return AuraSettings(
            geminiApiKey = prefs.getString("gemini_api_key", "") ?: "",
            geminiModel = prefs.getString("gemini_model", "gemini-2.5-flash") ?: "gemini-2.5-flash",
            fallbackBaseUrl = prefs.getString("fallback_base_url", "https://api.groq.com/openai/v1")
                ?: "https://api.groq.com/openai/v1",
            fallbackApiKey = prefs.getString("fallback_api_key", "") ?: "",
            fallbackModel = prefs.getString("fallback_model", "llama-3.3-70b-versatile")
                ?: "llama-3.3-70b-versatile",
            defaultMode = runCatching { AgentMode.valueOf(modeStr) }.getOrDefault(AgentMode.ACT),
            languageTag = prefs.getString("language_tag", "en-IN") ?: "en-IN",
            privacyShieldEnabled = prefs.getBoolean("privacy_shield", true),
            xrayOverlayEnabled = prefs.getBoolean("xray_overlay", false),
            showFloatingOrb = prefs.getBoolean("show_floating_orb", false),
            maxSteps = prefs.getInt("max_steps", 20)
        )
    }

    fun updateSettings(transform: (AuraSettings) -> AuraSettings) {
        val updated = transform(_settings.value)
        _settings.value = updated
        prefs.edit()
            .putString("gemini_api_key", updated.geminiApiKey)
            .putString("gemini_model", updated.geminiModel)
            .putString("fallback_base_url", updated.fallbackBaseUrl)
            .putString("fallback_api_key", updated.fallbackApiKey)
            .putString("fallback_model", updated.fallbackModel)
            .putString("default_mode", updated.defaultMode.name)
            .putString("language_tag", updated.languageTag)
            .putBoolean("privacy_shield", updated.privacyShieldEnabled)
            .putBoolean("xray_overlay", updated.xrayOverlayEnabled)
            .putBoolean("show_floating_orb", updated.showFloatingOrb)
            .putInt("max_steps", updated.maxSteps)
            .apply()
    }

    fun addRun(record: RunRecord) {
        val updated = (listOf(record) + _runs.value).take(40)
        _runs.value = updated
        val arr = JSONArray()
        updated.forEach { r ->
            arr.put(JSONObject().apply {
                put("id", r.id)
                put("goal", r.goal)
                put("mode", r.mode.name)
                put("steps", r.steps)
                put("avgLatencyMs", r.avgLatencyMs)
                put("tokenSavingsPercent", r.tokenSavingsPercent)
                put("status", r.status)
                put("timestampMs", r.timestampMs)
            })
        }
        prefs.edit().putString("runs_json", arr.toString()).apply()
    }

    private fun loadRuns(): List<RunRecord> {
        val raw = prefs.getString("runs_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                RunRecord(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    goal = o.optString("goal"),
                    mode = runCatching { AgentMode.valueOf(o.optString("mode")) }.getOrDefault(AgentMode.ACT),
                    steps = o.optInt("steps", 1),
                    avgLatencyMs = o.optLong("avgLatencyMs", 0L),
                    tokenSavingsPercent = o.optInt("tokenSavingsPercent", 85),
                    status = o.optString("status", "Done"),
                    timestampMs = o.optLong("timestampMs", System.currentTimeMillis())
                )
            }
        }.getOrDefault(emptyList())
    }

    fun addRecipe(title: String, command: String, description: String, mode: AgentMode) {
        val updated = listOf(
            SkillRecipe(UUID.randomUUID().toString(), title, command, description, mode)
        ) + _recipes.value
        saveRecipes(updated)
    }

    fun deleteRecipe(id: String) {
        saveRecipes(_recipes.value.filterNot { it.id == id })
    }

    private fun saveRecipes(list: List<SkillRecipe>) {
        _recipes.value = list
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(JSONObject().apply {
                put("id", r.id)
                put("title", r.title)
                put("command", r.command)
                put("description", r.description)
                put("mode", r.mode.name)
            })
        }
        prefs.edit().putString("recipes_json", arr.toString()).apply()
    }

    private fun loadRecipes(): List<SkillRecipe> {
        val raw = prefs.getString("recipes_json", null)
        if (raw == null) {
            return listOf(
                SkillRecipe(
                    id = "seed_swiggy",
                    title = "Best Biryani (Puttur)",
                    command = "Open Swiggy, search biryani in Puttur, pick the highest rated restaurant, add to cart and stop before payment.",
                    description = "Swiggy · Auto-stops at checkout",
                    mode = AgentMode.ACT
                ),
                SkillRecipe(
                    id = "seed_dark_guide",
                    title = "Guide: Dark Mode",
                    command = "Open Settings and show me where Dark Mode is using Guide Mode.",
                    description = "Settings · Spotlight highlight",
                    mode = AgentMode.GUIDE
                ),
                SkillRecipe(
                    id = "seed_hotspot",
                    title = "Enable Wi-Fi Hotspot",
                    command = "Open Settings and turn on Mobile Hotspot.",
                    description = "System · Hands-free toggle",
                    mode = AgentMode.ACT
                ),
                SkillRecipe(
                    id = "seed_youtube",
                    title = "Play Focus Music",
                    command = "Open YouTube and play lo-fi study music.",
                    description = "YouTube · Voice search & play",
                    mode = AgentMode.ACT
                )
            )
        }
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                SkillRecipe(
                    id = o.optString("id"),
                    title = o.optString("title"),
                    command = o.optString("command"),
                    description = o.optString("description"),
                    mode = runCatching { AgentMode.valueOf(o.optString("mode")) }.getOrDefault(AgentMode.ACT)
                )
            }
        }.getOrDefault(emptyList())
    }
}
