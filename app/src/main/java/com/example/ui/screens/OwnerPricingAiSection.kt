package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.ai.PricingAiUiState
import com.example.domain.model.PriceAnnouncement
import com.example.domain.model.PricingTier
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidDivider
import com.example.ui.components.LiquidPillBadge
import com.example.ui.components.LiquidPrimaryButton
import com.example.ui.components.LiquidSecondaryButton
import com.example.ui.components.LiquidSectionHeader
import com.example.ui.components.LiquidTextField
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusEmerald
import com.example.ui.util.Formatters

@Composable
fun OwnerPricingAiSection(
    pricingTiers: List<PricingTier>,
    pricingAiState: PricingAiUiState,
    isBusy: Boolean,
    onCalculateWithAi: (String) -> Unit,
    onClearProposal: () -> Unit,
    onPublishPricing: (List<PricingTier>, PriceAnnouncement) -> Unit,
    modifier: Modifier = Modifier
) {
    var instructionInput by remember { mutableStateOf("") }
    var showCatalogPreview by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        LiquidSectionHeader(title = "AI Pricing & Announcement Studio (Supabase Global Sync)")
        Spacer(Modifier.height(8.dp))

        GlassCard(
            highlighted = true,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("owner_ai_pricing_card")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidPillBadge(
                    text = "Supabase Connected",
                    color = MaterialTheme.colorScheme.primary,
                    icon = Icons.Rounded.AutoAwesome
                )
                LiquidPillBadge(
                    text = "Telegram Owner Verified",
                    color = StatusEmerald,
                    icon = Icons.Rounded.Public
                )
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = "Calculate updated subscription rates across your 10 GB – Cosmic Galaxy 500 TB plans with AI. Publishing automatically syncs prices to Supabase and broadcasts the customer announcement globally.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(12.dp))
            Text(
                text = "Quick Pricing Presets",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val presets = listOf(
                    "25% Off All Paid" to "Apply a 25% discount across all paid tiers from 50 GB to Cosmic Galaxy 500 TB (subtract 25% from monthly prices with a 25% promo discount badge) and announce the sale.",
                    "Cosmic 500 TB Deal" to "Keep Cosmic Galaxy Plan (500 TB) affordable at around 500,000 MMK effective monthly with a 30% promo badge and announce the launch.",
                    "Yearly +35% Bonus" to "Increase yearly billing discount to 35% on 1 TB through Cosmic Galaxy 500 TB plans while keeping monthly prices unchanged, and announce the yearly savings."
                )
                presets.forEach { (label, promptText) ->
                    LiquidSecondaryButton(
                        onClick = { instructionInput = promptText },
                        enabled = !isBusy && pricingAiState !is PricingAiUiState.Loading && pricingAiState !is PricingAiUiState.Streaming
                    ) {
                        Text(label, maxLines = 1)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            LiquidTextField(
                value = instructionInput,
                onValueChange = { instructionInput = it },
                inputTestTag = "owner_ai_pricing_input",
                label = "Price Adjustment Instruction",
                placeholder = "e.g. Set Cosmic Galaxy 500 TB to 450,000 MMK effective/mo and discount 1TB–10TB by 25%...",
                singleLine = false,
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(10.dp))
            val aiRunning = pricingAiState is PricingAiUiState.Loading || pricingAiState is PricingAiUiState.Streaming
            LiquidPrimaryButton(
                onClick = { onCalculateWithAi(instructionInput) },
                enabled = instructionInput.isNotBlank() && !isBusy && !aiRunning,
                isLoading = aiRunning,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("owner_ai_calculate_button")
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (aiRunning) "Calculating Prices..." else "Calculate Prices & Announcement with AI")
            }

            when (pricingAiState) {
                is PricingAiUiState.Idle -> Unit

                is PricingAiUiState.Loading -> {
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Preparing smart AI price calculation...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                is PricingAiUiState.Streaming -> {
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = pricingAiState.statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                is PricingAiUiState.Error -> {
                    Spacer(Modifier.height(12.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(StatusCoral.copy(alpha = 0.12f))
                            .border(0.8.dp, StatusCoral.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                            .padding(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = StatusCoral, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("AI Calculation Failed", style = MaterialTheme.typography.titleSmall, color = StatusCoral)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = pricingAiState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(6.dp))
                        TextButton(onClick = onClearProposal) {
                            Text("Dismiss")
                        }
                    }
                }

                is PricingAiUiState.ProposalReady -> {
                    val proposal = pricingAiState.proposal
                    var titleInput by remember(proposal) { mutableStateOf(proposal.announcement.title) }
                    var badgeInput by remember(proposal) { mutableStateOf(proposal.announcement.highlightBadge) }
                    var messageInput by remember(proposal) { mutableStateOf(proposal.announcement.message) }
                    var summaryInput by remember(proposal) { mutableStateOf(proposal.announcement.changedSummary) }
                    var effectiveInput by remember(proposal) { mutableStateOf(proposal.announcement.effectiveNote) }

                    Spacer(Modifier.height(14.dp))
                    LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                    Spacer(Modifier.height(12.dp))

                    Text("Smart AI Calculation Rationale", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = proposal.rationale,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Proposed Plan Changes (${proposal.diffs.size})",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(Modifier.height(6.dp))

                    if (proposal.diffs.isEmpty()) {
                        Text(
                            text = "No numeric price fields were altered. You can still publish the announcement or adjust your instruction.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.45f))
                                .border(0.75.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            proposal.diffs.forEach { diff ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = diff.updated.label,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = if (diff.updated.id == "tier_500tb") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "${Formatters.formatMmk(diff.previous.effectiveMonthlyPriceMmk())} → ${Formatters.formatMmk(diff.updated.effectiveMonthlyPriceMmk())}/mo",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StatusEmerald
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = "${diff.updated.promoDiscountPercent}% promo",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = StatusAmber
                                        )
                                        Text(
                                            text = "Yr ${diff.updated.yearlyDiscountPercent}% off",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Campaign, contentDescription = null, tint = StatusAmber, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Customer Announcement Preview", style = MaterialTheme.typography.titleSmall)
                    }
                    Spacer(Modifier.height(8.dp))
                    LiquidTextField(
                        value = badgeInput,
                        onValueChange = { badgeInput = it },
                        label = "Announcement Badge",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    LiquidTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        label = "Announcement Headline",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    LiquidTextField(
                        value = messageInput,
                        onValueChange = { messageInput = it },
                        label = "Announcement Message (Shown to All Users)",
                        singleLine = false,
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    LiquidTextField(
                        value = summaryInput,
                        onValueChange = { summaryInput = it },
                        label = "Rate Highlights Line",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    LiquidTextField(
                        value = effectiveInput,
                        onValueChange = { effectiveInput = it },
                        label = "Effective Timing Note",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidSecondaryButton(
                            onClick = onClearProposal,
                            enabled = !isBusy,
                            modifier = Modifier.weight(0.85f)
                        ) {
                            Text("Discard")
                        }
                        LiquidPrimaryButton(
                            onClick = {
                                val editedAnnouncement = proposal.announcement.copy(
                                    title = titleInput.trim().ifBlank { proposal.announcement.title },
                                    message = messageInput.trim().ifBlank { proposal.announcement.message },
                                    highlightBadge = badgeInput.trim().ifBlank { proposal.announcement.highlightBadge },
                                    changedSummary = summaryInput.trim(),
                                    effectiveNote = effectiveInput.trim().ifBlank { proposal.announcement.effectiveNote }
                                )
                                onPublishPricing(proposal.updatedTiers, editedAnnouncement)
                            },
                            enabled = !isBusy,
                            isLoading = isBusy,
                            modifier = Modifier
                                .weight(1.65f)
                                .testTag("owner_ai_publish_button")
                        ) {
                            Text("Apply & Sync to Supabase")
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            TextButton(
                onClick = { showCatalogPreview = !showCatalogPreview },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = if (showCatalogPreview) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null
                )
                Spacer(Modifier.width(4.dp))
                Text(if (showCatalogPreview) "Hide Live Plan Prices (${pricingTiers.size})" else "Inspect Live Plan Prices (${pricingTiers.size})")
            }

            if (showCatalogPreview) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.45f))
                        .border(0.75.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    pricingTiers.forEach { tier ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = tier.label,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (tier.id == "tier_500tb") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (tier.monthlyPriceMmk == 0L) "Free" else "${Formatters.formatMmk(tier.effectiveMonthlyPriceMmk())}/mo",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (tier.monthlyPriceMmk == 0L) StatusEmerald else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}
