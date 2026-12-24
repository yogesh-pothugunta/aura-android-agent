package com.aura.agent

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.aura.agent.model.OrbVisualState
import com.aura.agent.service.AuraAccessibilityService
import com.aura.agent.ui.components.ObsidianEmeraldBackdrop
import com.aura.agent.ui.screens.HomeScreen
import com.aura.agent.ui.screens.MetricsScreen
import com.aura.agent.ui.screens.SettingsScreen
import com.aura.agent.ui.screens.SkillsScreen
import com.aura.agent.ui.theme.AuraColors
import com.aura.agent.ui.theme.AuraTheme

private enum class AuraTab(val label: String, val icon: ImageVector) {
    HOME("Deck", Icons.Rounded.AutoAwesome),
    SKILLS("Skills", Icons.Rounded.Bolt),
    METRICS("Metrics", Icons.Rounded.Insights),
    SETTINGS("Setup", Icons.Rounded.Tune)
}

class MainActivity : ComponentActivity() {

    private val micLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val app = application as AuraApplication
        val store = app.store
        val engine = app.agentEngine
        val voice = app.voiceController

        setContent {
            AuraTheme {
                var currentTab by remember { mutableStateOf(AuraTab.HOME) }
                val uiState by engine.uiState.collectAsState()
                val settings by store.settings.collectAsState()
                val recipes by store.recipes.collectAsState()
                val runs by store.runs.collectAsState()
                val serviceConnected by AuraAccessibilityService.isConnected.collectAsState()

                ObsidianEmeraldBackdrop(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                    ) {
                        when (currentTab) {
                            AuraTab.HOME -> HomeScreen(
                                uiState = uiState,
                                serviceConnected = serviceConnected,
                                hasApiKey = settings.geminiApiKey.isNotBlank() || settings.fallbackApiKey.isNotBlank(),
                                languageTag = settings.languageTag,
                                recipes = recipes,
                                recentRuns = runs,
                                onModeChange = { engine.setMode(it) },
                                onRunCommand = { cmd -> engine.startGoal(cmd) },
                                onVoiceTap = {
                                    if (!hasMicPermission()) {
                                        requestRuntimePermissions()
                                        return@HomeScreen
                                    }
                                    engine.setOrbState(OrbVisualState.LISTENING, "Listening…")
                                    voice.startListening(
                                        languageTag = settings.languageTag,
                                        onResult = { spoken -> engine.startGoal(spoken) },
                                        onError = { err -> engine.setOrbState(OrbVisualState.IDLE, err) }
                                    )
                                },
                                onStopTap = { engine.stop("Stopped by user") },
                                onOpenSettings = { currentTab = AuraTab.SETTINGS }
                            )

                            AuraTab.SKILLS -> SkillsScreen(
                                recipes = recipes,
                                onRunRecipe = { cmd, mode ->
                                    currentTab = AuraTab.HOME
                                    engine.startGoal(cmd, mode)
                                },
                                onDeleteRecipe = { store.deleteRecipe(it) }
                            )

                            AuraTab.METRICS -> MetricsScreen(runs = runs)

                            AuraTab.SETTINGS -> SettingsScreen(
                                settings = settings,
                                serviceConnected = serviceConnected,
                                onUpdateSettings = { store.updateSettings(it) },
                                onToggleOverlay = { enabled ->
                                    val svc = AuraAccessibilityService.instance
                                    if (enabled) svc?.showOverlay() else svc?.hideOverlay()
                                },
                                onRequestMicPermission = { requestRuntimePermissions() }
                            )
                        }

                        // Smoked Crystal Glass Bottom Navigation Dock
                        FloatingBottomDock(
                            currentTab = currentTab,
                            onSelect = { currentTab = it },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 18.dp, vertical = 14.dp)
                        )
                    }
                }
            }
        }
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun requestRuntimePermissions() {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        micLauncher.launch(perms.toTypedArray())
    }
}

@Composable
private fun FloatingBottomDock(
    currentTab: AuraTab,
    onSelect: (AuraTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(Color(0xD907130F))
            .border(1.dp, AuraColors.GoldRim, RoundedCornerShape(28.dp))
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically
    ) {
        AuraTab.entries.forEach { tab ->
            val selected = tab == currentTab
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (selected) AuraColors.JadePrimary.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable { onSelect(tab) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Icon(
                    imageVector = tab.icon,
                    contentDescription = tab.label,
                    tint = if (selected) AuraColors.JadeBright else AuraColors.TextMuted,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = tab.label,
                    color = if (selected) AuraColors.TextPrimary else AuraColors.TextMuted,
                    fontSize = 10.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                )
            }
        }
    }
}
