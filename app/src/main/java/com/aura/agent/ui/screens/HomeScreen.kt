package com.aura.agent.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.agent.model.AgentMode
import com.aura.agent.model.AgentUiSnapshot
import com.aura.agent.model.OrbVisualState
import com.aura.agent.model.RunRecord
import com.aura.agent.model.SkillRecipe
import com.aura.agent.ui.components.EmeraldGlassCard
import com.aura.agent.ui.components.MoltenJadeOrb
import com.aura.agent.ui.theme.AuraColors

@Composable
fun HomeScreen(
    uiState: AgentUiSnapshot,
    serviceConnected: Boolean,
    hasApiKey: Boolean,
    languageTag: String,
    recipes: List<SkillRecipe>,
    recentRuns: List<RunRecord>,
    onModeChange: (AgentMode) -> Unit,
    onRunCommand: (String) -> Unit,
    onVoiceTap: () -> Unit,
    onStopTap: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var prompt by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header + Mode Rocker
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = if (serviceConnected) "READY · ${if (languageTag.startsWith("te")) "తెలుగు" else "EN-IN"}" else "SETUP REQUIRED",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (serviceConnected) AuraColors.JadeBright else AuraColors.ChampagneGold
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Aura",
                        style = MaterialTheme.typography.displaySmall,
                        color = AuraColors.TextPrimary
                    )
                }

                // Guide / Act Pill Switch
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .background(AuraColors.GlassSurfaceStrong)
                        .border(1.dp, AuraColors.GoldRim, RoundedCornerShape(24.dp))
                        .padding(4.dp)
                ) {
                    ModeChip(
                        label = "Guide",
                        selected = uiState.mode == AgentMode.GUIDE,
                        onClick = { onModeChange(AgentMode.GUIDE) }
                    )
                    ModeChip(
                        label = "Act",
                        selected = uiState.mode == AgentMode.ACT,
                        onClick = { onModeChange(AgentMode.ACT) }
                    )
                }
            }
        }

        // Warning banner if Accessibility or API key missing
        if (!serviceConnected || !hasApiKey) {
            item {
                EmeraldGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenSettings() },
                    cornerRadius = 18.dp,
                    borderColor = AuraColors.ChampagneGold.copy(alpha = 0.5f),
                    contentPadding = 14.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (!serviceConnected) "Enable Accessibility Service" else "Add Free Gemini API Key",
                                style = MaterialTheme.typography.titleMedium,
                                color = AuraColors.ChampagneGold
                            )
                            Text(
                                text = "Tap to finish 1-minute setup in Settings.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AuraColors.TextMuted
                            )
                        }
                        Icon(
                            Icons.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = AuraColors.ChampagneGold
                        )
                    }
                }
            }
        }

        // Living Molten Jade Orb Hero
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier.clickable {
                        if (uiState.isRunning) onStopTap() else onVoiceTap()
                    }
                ) {
                    MoltenJadeOrb(
                        state = uiState.orbState,
                        size = 176.dp
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (uiState.isRunning) uiState.statusMessage else "How can I help?",
                    style = MaterialTheme.typography.headlineSmall,
                    color = AuraColors.TextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = when (uiState.orbState) {
                        OrbVisualState.LISTENING -> "Listening… speak naturally"
                        OrbVisualState.THINKING -> "Step ${uiState.stepIndex} · Reading UI Tree"
                        OrbVisualState.ACTING -> "Executing hands-free…"
                        OrbVisualState.PAUSED -> "Safety Hold · Your turn"
                        OrbVisualState.IDLE -> "Tap the orb to speak · ${if (uiState.mode == AgentMode.GUIDE) "Guide Mode" else "Act Mode"}"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (uiState.orbState == OrbVisualState.PAUSED) AuraColors.AmberHold else AuraColors.TextMuted
                )
            }
        }

        // Command Input Glass Bar
        item {
            EmeraldGlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                contentPadding = 10.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(AuraColors.JadePrimary.copy(alpha = 0.18f))
                            .border(1.dp, AuraColors.JadePrimary.copy(alpha = 0.4f), CircleShape)
                            .clickable { onVoiceTap() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Mic,
                            contentDescription = "Voice",
                            tint = AuraColors.JadeSoft,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        if (prompt.isEmpty()) {
                            Text(
                                text = "Swiggy biryani in Puttur…",
                                color = AuraColors.TextMuted,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        BasicTextField(
                            value = prompt,
                            onValueChange = { prompt = it },
                            textStyle = TextStyle(
                                color = AuraColors.TextPrimary,
                                fontSize = 14.sp
                            ),
                            cursorBrush = SolidColor(AuraColors.JadeBright),
                            maxLines = 2,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                brush = if (uiState.isRunning) {
                                    Brush.linearGradient(listOf(AuraColors.DangerRose, Color(0xFFBE123C)))
                                } else {
                                    Brush.linearGradient(listOf(AuraColors.JadePrimary, AuraColors.JadeDeep))
                                }
                            )
                            .clickable {
                                if (uiState.isRunning) {
                                    onStopTap()
                                } else if (prompt.isNotBlank()) {
                                    onRunCommand(prompt)
                                    prompt = ""
                                } else {
                                    onVoiceTap()
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (uiState.isRunning) Icons.Rounded.Stop else Icons.Rounded.ArrowForward,
                            contentDescription = "Run",
                            tint = Color(0xFF03120D),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Live Step Timeline when running or paused
        item {
            AnimatedVisibility(visible = uiState.timelineSteps.isNotEmpty()) {
                EmeraldGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    contentPadding = 14.dp
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "LIVE EXECUTION TRACE",
                            style = MaterialTheme.typography.labelSmall,
                            color = AuraColors.ChampagneGold
                        )
                        uiState.timelineSteps.takeLast(5).forEach { step ->
                            Text(
                                text = "• $step",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AuraColors.TextPrimary
                            )
                        }
                    }
                }
            }
        }

        // Quick Skill Chips
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Quick Skills",
                    style = MaterialTheme.typography.titleMedium,
                    color = AuraColors.TextPrimary
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(recipes.take(4)) { recipe ->
                        EmeraldGlassCard(
                            modifier = Modifier
                                .width(196.dp)
                                .clickable { onRunCommand(recipe.command) },
                            cornerRadius = 18.dp,
                            contentPadding = 14.dp
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = recipe.mode.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AuraColors.JadeBright
                                )
                                Text(
                                    text = recipe.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = AuraColors.TextPrimary,
                                    maxLines = 1
                                )
                                Text(
                                    text = recipe.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AuraColors.TextMuted,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        // Recent Runs
        if (recentRuns.isNotEmpty()) {
            item {
                Text(
                    text = "Recent Activity",
                    style = MaterialTheme.typography.titleMedium,
                    color = AuraColors.TextPrimary
                )
            }
            items(recentRuns.take(4)) { run ->
                EmeraldGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 18.dp,
                    contentPadding = 14.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = run.goal,
                                style = MaterialTheme.typography.titleMedium,
                                color = AuraColors.TextPrimary,
                                maxLines = 1
                            )
                            Text(
                                text = "${run.steps} steps · ${run.avgLatencyMs}ms · ${run.tokenSavingsPercent}% saved",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AuraColors.TextMuted
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(AuraColors.JadePrimary.copy(alpha = 0.16f))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = run.status,
                                style = MaterialTheme.typography.labelSmall,
                                color = AuraColors.JadeSoft
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(92.dp)) }
    }
}

@Composable
private fun ModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(
                if (selected) Brush.linearGradient(listOf(AuraColors.JadePrimary, AuraColors.JadeDeep))
                else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
            )
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) Color(0xFF03120D) else AuraColors.TextMuted,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
