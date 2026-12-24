package com.aura.agent.ui.screens

import android.content.Intent
import android.provider.Settings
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.aura.agent.model.AuraSettings
import com.aura.agent.ui.components.EmeraldGlassCard
import com.aura.agent.ui.theme.AuraColors

@Composable
fun SettingsScreen(
    settings: AuraSettings,
    serviceConnected: Boolean,
    onUpdateSettings: ((AuraSettings) -> AuraSettings) -> Unit,
    onToggleOverlay: (Boolean) -> Unit,
    onRequestMicPermission: () -> Unit
) {
    val context = LocalContext.current
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = AuraColors.JadeBright,
        unfocusedBorderColor = AuraColors.GoldRim,
        focusedTextColor = AuraColors.TextPrimary,
        unfocusedTextColor = AuraColors.TextPrimary,
        focusedLabelColor = AuraColors.JadeBright,
        unfocusedLabelColor = AuraColors.TextMuted,
        cursorColor = AuraColors.JadeBright
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text(
                    text = "CONFIGURATION",
                    style = MaterialTheme.typography.labelSmall,
                    color = AuraColors.ChampagneGold
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Setup & Keys",
                    style = MaterialTheme.typography.displaySmall,
                    color = AuraColors.TextPrimary
                )
            }
        }

        // Permissions Checklist
        item {
            EmeraldGlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 22.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Permissions", style = MaterialTheme.typography.titleMedium, color = AuraColors.TextPrimary)

                    PermissionRow(
                        title = "Accessibility Service",
                        subtitle = if (serviceConnected) "Connected & active" else "Tap to open Android Accessibility Settings",
                        active = serviceConnected,
                        onClick = {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                    )
                    PermissionRow(
                        title = "Microphone Access",
                        subtitle = "Required for English / Telugu voice commands",
                        active = true,
                        onClick = onRequestMicPermission
                    )
                }
            }
        }

        // Free API Keys (Direct on-phone)
        item {
            EmeraldGlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 22.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Free AI Brain (On-Phone)", style = MaterialTheme.typography.titleMedium, color = AuraColors.TextPrimary)
                    Text(
                        "Paste your free Google AI Studio key. Optional Groq/OpenRouter fallback auto-triggers if rate limited.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AuraColors.TextMuted
                    )

                    OutlinedTextField(
                        value = settings.geminiApiKey,
                        onValueChange = { k -> onUpdateSettings { it.copy(geminiApiKey = k) } },
                        label = { Text("Gemini API Key (Free)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = settings.geminiModel,
                        onValueChange = { m -> onUpdateSettings { it.copy(geminiModel = m) } },
                        label = { Text("Gemini Model") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = settings.fallbackApiKey,
                        onValueChange = { k -> onUpdateSettings { it.copy(fallbackApiKey = k) } },
                        label = { Text("Fallback API Key (Groq / OpenRouter, optional)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Toggles
        item {
            EmeraldGlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 22.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Controls & Safety", style = MaterialTheme.typography.titleMedium, color = AuraColors.TextPrimary)

                    ToggleRow(
                        title = "Floating Aura Orb",
                        subtitle = "Show draggable overlay pill across apps",
                        checked = settings.showFloatingOrb,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(showFloatingOrb = checked) }
                            onToggleOverlay(checked)
                        }
                    )
                    ToggleRow(
                        title = "Privacy Shield",
                        subtitle = "Block UPI/Banks & redact OTP/passwords",
                        checked = settings.privacyShieldEnabled,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(privacyShieldEnabled = checked) }
                        }
                    )
                    ToggleRow(
                        title = "X-Ray UI-Tree Mode",
                        subtitle = "Draw live node bounding boxes on screen",
                        checked = settings.xrayOverlayEnabled,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(xrayOverlayEnabled = checked) }
                        }
                    )
                    ToggleRow(
                        title = "Telugu Voice (తెలుగు)",
                        subtitle = "Switch SpeechRecognizer to te-IN",
                        checked = settings.languageTag.startsWith("te"),
                        onCheckedChange = { te ->
                            onUpdateSettings { it.copy(languageTag = if (te) "te-IN" else "en-IN") }
                        }
                    )
                }
            }
        }

        item { Spacer(Modifier.height(92.dp)) }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .clickable { onClick() }
            .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = AuraColors.TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = AuraColors.TextMuted)
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(if (active) AuraColors.JadePrimary.copy(alpha = 0.2f) else AuraColors.ChampagneGold.copy(alpha = 0.2f))
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Text(
                text = if (active) "ON" else "SETUP",
                style = MaterialTheme.typography.labelSmall,
                color = if (active) AuraColors.JadeSoft else AuraColors.ChampagneGold
            )
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = AuraColors.TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = AuraColors.TextMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF03120D),
                checkedTrackColor = AuraColors.JadePrimary,
                uncheckedTrackColor = Color.White.copy(alpha = 0.12f)
            )
        )
    }
}
