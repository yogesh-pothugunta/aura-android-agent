package com.aura.agent.ui.screens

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.aura.agent.model.SkillRecipe
import com.aura.agent.ui.components.EmeraldGlassCard
import com.aura.agent.ui.theme.AuraColors

@Composable
fun SkillsScreen(
    recipes: List<SkillRecipe>,
    onRunRecipe: (SkillRecipe) -> Unit,
    onDeleteRecipe: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text(
                    text = "REUSABLE WORKFLOWS",
                    style = MaterialTheme.typography.labelSmall,
                    color = AuraColors.ChampagneGold
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Saved Skills",
                    style = MaterialTheme.typography.displaySmall,
                    color = AuraColors.TextPrimary
                )
                Text(
                    text = "One-tap multi-step voice goals tailored for your phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AuraColors.TextMuted
                )
            }
        }

        items(recipes, key = { it.id }) { recipe ->
            EmeraldGlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                contentPadding = 16.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (recipe.recordedSteps.isNotEmpty()) {
                                "0 TOKENS · REPLAY (${recipe.recordedSteps.size} steps)"
                            } else {
                                "${recipe.mode.name} · AI SKILL"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (recipe.recordedSteps.isNotEmpty()) AuraColors.ChampagneGold else AuraColors.JadeBright
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = recipe.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = AuraColors.TextPrimary
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = recipe.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = AuraColors.TextMuted
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { onDeleteRecipe(recipe.id) }) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete",
                                tint = AuraColors.TextMuted
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    Brush.linearGradient(listOf(AuraColors.JadePrimary, AuraColors.JadeDeep))
                                )
                                .clickable { onRunRecipe(recipe) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = "Run",
                                tint = Color(0xFF03120D)
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(92.dp)) }
    }
}
