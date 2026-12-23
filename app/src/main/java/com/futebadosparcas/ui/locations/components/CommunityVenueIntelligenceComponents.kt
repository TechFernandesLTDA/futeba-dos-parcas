package com.futebadosparcas.ui.locations.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachMoney
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.SportsSoccer
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.futebadosparcas.domain.model.CommunityPricingSummary
import com.futebadosparcas.domain.model.CommunityVenueIntelligenceFormatter
import com.futebadosparcas.domain.model.ContributorTier
import com.futebadosparcas.domain.model.PricingConfidenceLevel
import com.futebadosparcas.domain.model.VenueIntelligenceScore
import com.futebadosparcas.domain.model.VenueModality

/**
 * Badge de nível do contribuidor comunitário usando exclusivamente tokens Material 3.
 */
@Composable
fun ContributorTierBadge(
    tier: ContributorTier,
    modifier: Modifier = Modifier,
    points: Int? = null
) {
    val (containerColor, contentColor) = when (tier) {
        ContributorTier.EMBAIXADOR ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        ContributorTier.CURADOR ->
            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        ContributorTier.BOLEIRO_VERIFICADO ->
            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        ContributorTier.OLHEIRO ->
            MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    val badgeText = if (points != null && points >= 0) {
        "${tier.displayName} · $points pts"
    } else {
        tier.displayName
    }

    Surface(
        modifier = modifier.semantics {
            contentDescription = "Nível de contribuidor: $badgeText"
        },
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        contentColor = contentColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.VerifiedUser,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = badgeText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Card de preços comunitários exibindo mediana, faixa min/max, nível de confiança,
 * contagem de relatos, quebra por modalidade e CTA para colaborar ou atualizar.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CommunityPricingCard(
    pricingSummary: CommunityPricingSummary?,
    onContributePrice: () -> Unit,
    modifier: Modifier = Modifier,
    onConfirmPrice: (() -> Unit)? = null,
    onRejectPrice: (() -> Unit)? = null,
    isActionLoading: Boolean = false
) {
    val hasData = pricingSummary?.hasData() == true
    val confidenceLevel = pricingSummary?.resolvedConfidenceLevel() ?: PricingConfidenceLevel.NONE
    val (confidenceContainer, confidenceContent) = when (confidenceLevel) {
        PricingConfidenceLevel.HIGH ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        PricingConfidenceLevel.MEDIUM ->
            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        PricingConfidenceLevel.LOW ->
            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        PricingConfidenceLevel.NONE ->
            MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (hasData) {
                val confProgress = ((pricingSummary?.confidenceScore ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { confProgress },
                    modifier = Modifier.fillMaxWidth(),
                    color = confidenceContent,
                    trackColor = confidenceContainer
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AttachMoney,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Preços da comunidade",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = confidenceContainer,
                    contentColor = confidenceContent
                ) {
                    Text(
                        text = CommunityVenueIntelligenceFormatter.formatConfidenceLabel(
                            confidenceLevel = pricingSummary?.confidenceLevel,
                            confidenceScore = pricingSummary?.confidenceScore ?: 0.0,
                            sampleCount = pricingSummary?.sampleCount ?: 0
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (hasData && pricingSummary != null) {
                val medianText = pricingSummary.medianHourly?.takeIf { it > 0.0 }?.let {
                    "${CommunityVenueIntelligenceFormatter.formatBrl(it)}/h"
                } ?: CommunityVenueIntelligenceFormatter.formatBrlRange(
                    minHourly = pricingSummary.minHourly,
                    maxHourly = pricingSummary.maxHourly
                )

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = medianText,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Faixa relatada: ${
                            CommunityVenueIntelligenceFormatter.formatBrlRange(
                                minHourly = pricingSummary.minHourly,
                                maxHourly = pricingSummary.maxHourly,
                                medianHourly = pricingSummary.medianHourly
                            )
                        }",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    pricingSummary.medianPerPlayer?.takeIf { it > 0.0 }?.let { perPlayer ->
                        Text(
                            text = "Média por jogador: ${CommunityVenueIntelligenceFormatter.formatBrl(perPlayer)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = CommunityVenueIntelligenceFormatter.formatSampleCountLabel(pricingSummary.sampleCount),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (pricingSummary.byModality.isNotEmpty()) {
                    HorizontalDivider()
                    Text(
                        text = "Por modalidade",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pricingSummary.byModality.entries.forEach { (modalityKey, breakdown) ->
                            val modalityLabel = VenueModality.fromString(modalityKey).displayName
                            val priceLabel = CommunityVenueIntelligenceFormatter.formatBrlRange(
                                minHourly = breakdown.minHourly,
                                maxHourly = breakdown.maxHourly,
                                medianHourly = breakdown.medianHourly
                            )
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "$modalityLabel · ${breakdown.sampleCount}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = priceLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = "Ainda não há preços confirmados pela comunidade para esta quadra. Ajude os boleiros informando quanto custa a hora.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (hasData && (onConfirmPrice != null || onRejectPrice != null)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (onConfirmPrice != null) {
                        OutlinedButton(
                            onClick = onConfirmPrice,
                            enabled = !isActionLoading,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = "Confere", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (onRejectPrice != null) {
                        OutlinedButton(
                            onClick = onRejectPrice,
                            enabled = !isActionLoading,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = "Desatualizado", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onContributePrice,
                enabled = !isActionLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Text(
                    text = if (hasData) "Atualizar ou validar preço" else "Informar preço da quadra",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Banner "É dono desta quadra?" exibindo tração e inteligência da quadra no app
 * com botões de contato direto por E-mail (`contato@techfernandes.com.br`) e WhatsApp.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OwnerClaimBannerCard(
    locationName: String,
    intelligenceScore: VenueIntelligenceScore,
    onClaimByEmail: () -> Unit,
    onClaimByWhatsApp: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenClaimForm: (() -> Unit)? = null
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Storefront,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(24.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "É dono desta quadra?",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Assuma o perfil oficial de \"$locationName\" e gerencie horários, preços e reservas.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VenueTractionStat(
                    icon = Icons.Outlined.SportsSoccer,
                    label = "${intelligenceScore.gamesCount.coerceAtLeast(0)} jogos"
                )
                VenueTractionStat(
                    icon = Icons.Outlined.StarOutline,
                    label = "${intelligenceScore.reviewsCount.coerceAtLeast(0)} avaliações"
                )
                VenueTractionStat(
                    icon = Icons.Outlined.Groups,
                    label = "${intelligenceScore.communityContributorsCount.coerceAtLeast(0)} contribuidores"
                )
                VenueTractionStat(
                    icon = Icons.Outlined.VerifiedUser,
                    label = "Score ${intelligenceScore.clampedIntelligenceScore()}/100"
                )
            }

            if (intelligenceScore.hasActiveOwnershipClaim) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ) {
                    Text(
                        text = "Já existe uma solicitação de reivindicação em análise para esta quadra.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (onOpenClaimForm != null) {
                    Button(
                        onClick = onOpenClaimForm,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.VerifiedUser,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Solicitar acesso pelo app",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Button(
                    onClick = onClaimByEmail,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Email,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "E-mail (${CommunityVenueIntelligenceFormatter.SUPPORT_EMAIL})",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onClaimByWhatsApp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Chat,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Falar no WhatsApp",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun VenueTractionStat(
    icon: ImageVector,
    label: String
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
