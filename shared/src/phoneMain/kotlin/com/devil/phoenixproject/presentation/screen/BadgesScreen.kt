package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.repository.BadgeWithProgress
import com.devil.phoenixproject.domain.model.*
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixDialogButtonStyle
import com.devil.phoenixproject.presentation.components.PhoenixDialogButton
import com.devil.phoenixproject.presentation.components.LoadingIndicator
import com.devil.phoenixproject.presentation.components.LoadingIndicatorSize
import com.devil.phoenixproject.presentation.components.PhoenixFilterPill
import com.devil.phoenixproject.presentation.components.PhoenixFlatCard
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.RpgAttributeCard
import com.devil.phoenixproject.presentation.components.getBadgeIcon
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.ResponsiveDimensions
import com.devil.phoenixproject.presentation.util.WindowWidthSizeClass
import com.devil.phoenixproject.presentation.viewmodel.GamificationViewModel
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import com.devil.phoenixproject.ui.theme.FlameOrange
import com.devil.phoenixproject.ui.theme.FlameRed
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import projectphoenix.shared.generated.resources.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BadgesScreen(
    mainViewModel: com.devil.phoenixproject.presentation.viewmodel.MainViewModel,
    viewModel: GamificationViewModel = koinViewModel(),
) {
    val badges by viewModel.filteredBadges.collectAsState()
    val selectedCategory by viewModel.selectedCategory.collectAsState()
    val streakInfo by viewModel.streakInfo.collectAsState()
    val gamificationStats by viewModel.gamificationStats.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val weightUnit by mainViewModel.weightUnit.collectAsState()
    val rpgProfile by viewModel.rpgProfile.collectAsState()

    var selectedBadge by remember { mutableStateOf<BadgeWithProgress?>(null) }

    // Clear topbar title to allow dynamic title from EnhancedMainScreen
    LaunchedEffect(Unit) {
        mainViewModel.updateTopBarTitle("")
        viewModel.loadRpgProfile()
    }

    BadgesContent(
        isLoading = isLoading,
        streakInfo = streakInfo,
        totalWorkouts = gamificationStats.totalWorkouts,
        earnedCount = viewModel.earnedBadgeCount,
        totalCount = viewModel.totalBadgeCount,
        rpgProfile = rpgProfile,
        selectedCategory = selectedCategory,
        onCategorySelected = viewModel::selectCategory,
        badges = badges,
        onBadgeClick = { selectedBadge = it },
    )

    // Badge Detail Dialog
    selectedBadge?.let { badge ->
        BadgeDetailDialog(
            badgeWithProgress = badge,
            weightUnit = weightUnit,
            onDismiss = { selectedBadge = null },
        )
    }
}

@Composable
internal fun BadgesContent(
    isLoading: Boolean,
    streakInfo: StreakInfo,
    totalWorkouts: Int,
    earnedCount: Int,
    totalCount: Int,
    rpgProfile: RpgProfile?,
    selectedCategory: BadgeCategory?,
    onCategorySelected: (BadgeCategory?) -> Unit,
    badges: List<BadgeWithProgress>,
    onBadgeClick: (BadgeWithProgress) -> Unit,
) {
    val contentMaxWidth = ResponsiveDimensions.contentMaxWidth()

    PhoenixScreenBackground {
        val constrainedModifier = if (contentMaxWidth != null) {
            Modifier.widthIn(max = contentMaxWidth).fillMaxSize()
        } else {
            Modifier.fillMaxSize()
        }

        if (isLoading) {
            Box(
                modifier = constrainedModifier,
                contentAlignment = Alignment.Center,
            ) {
                LoadingIndicator(LoadingIndicatorSize.Large)
            }
        } else {
            val windowSizeClass = LocalWindowSizeClass.current
            val gridColumns = when (windowSizeClass.widthSizeClass) {
                WindowWidthSizeClass.Expanded -> 6
                WindowWidthSizeClass.Medium -> 4
                WindowWidthSizeClass.Compact -> 3
            }
            // Full-width blocks sit a section gap apart; badge cards a row gap apart.
            val blockGap = Modifier.padding(
                bottom = PhoenixScreenDefaults.SectionSpacing - PhoenixScreenDefaults.RowSpacing,
            )

            LazyVerticalGrid(
                columns = GridCells.Fixed(gridColumns),
                contentPadding = PhoenixScreenDefaults.ContentPadding,
                horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                modifier = constrainedModifier,
            ) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "summary") {
                    SummaryCard(
                        streakInfo = streakInfo,
                        totalWorkouts = totalWorkouts,
                        totalBadges = earnedCount,
                        modifier = blockGap,
                    )
                }

                rpgProfile?.let { profile ->
                    item(span = { GridItemSpan(maxLineSpan) }, key = "rpg_header") {
                        RpgAttributeCard(profile = profile, modifier = blockGap)
                    }
                }

                item(span = { GridItemSpan(maxLineSpan) }, key = "badge_progress") {
                    BadgeProgress(
                        earnedCount = earnedCount,
                        totalCount = totalCount,
                        modifier = blockGap,
                    )
                }

                item(span = { GridItemSpan(maxLineSpan) }, key = "category_filter_row") {
                    CategoryFilterRow(
                        selectedCategory = selectedCategory,
                        onCategorySelected = onCategorySelected,
                        modifier = blockGap,
                    )
                }

                items(badges, key = { it.badge.id }) { badgeWithProgress ->
                    val isSecretLocked = badgeWithProgress.badge.isSecret && !badgeWithProgress.isEarned
                    BadgeCard(
                        badgeWithProgress = badgeWithProgress,
                        onClick = if (isSecretLocked) {
                            null
                        } else {
                            { onBadgeClick(badgeWithProgress) }
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun SummaryCard(streakInfo: StreakInfo, totalWorkouts: Int, totalBadges: Int, modifier: Modifier = Modifier) {
    // lens-state-patterns-14: map streak tiers to Color.kt flame constants so the
    // summary stays aligned with other fire-gradient uses in the app.
    val fireColor = when {
        streakInfo.currentStreak >= 30 -> FlameRed        // most intense — outer flame
        streakInfo.currentStreak >= 7 -> FlameOrange      // sustained — core flame
        streakInfo.currentStreak >= 3 -> MaterialTheme.colorScheme.secondary // warming up, legible on both themes
        streakInfo.currentStreak > 0 -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    PhoenixFlatCard(modifier = modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
            SummaryStat(
                icon = Icons.Default.LocalFireDepartment,
                tint = fireColor,
                value = streakInfo.currentStreak,
                label = stringResource(Res.string.badges_day_streak),
                modifier = Modifier.weight(1f),
            ) {
                if (streakInfo.isAtRisk) {
                    Text(
                        text = stringResource(Res.string.badges_at_risk),
                        style = MaterialTheme.typography.labelSmall,
                        color = AccessibilityTheme.colors.error,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            SummaryStat(
                icon = Icons.Outlined.FitnessCenter,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                value = totalWorkouts,
                label = stringResource(Res.string.badges_workouts_label),
                modifier = Modifier.weight(1f),
            )
            SummaryStat(
                icon = Icons.Default.MilitaryTech,
                tint = MaterialTheme.colorScheme.secondary,
                value = totalBadges,
                label = stringResource(Res.string.badges_label),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SummaryStat(
    icon: ImageVector,
    tint: Color,
    value: Int,
    label: String,
    modifier: Modifier = Modifier,
    extra: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(28.dp))
        Text("$value", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        extra()
    }
}

@Composable
internal fun BadgeProgress(earnedCount: Int, totalCount: Int, modifier: Modifier = Modifier) {
    val progress = if (totalCount > 0) earnedCount.toFloat() / totalCount else 0f

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
            Text(
                text = stringResource(Res.string.badges_progress_title),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(Res.string.badges_fraction, earnedCount, totalCount),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
        ProgressBar(progress, MaterialTheme.colorScheme.primary, 8.dp)
    }
}

/** Rounded progress bar without the Material stop indicator or gap. */
@Composable
private fun ProgressBar(progress: Float, color: Color, height: Dp) {
    LinearProgressIndicator(
        progress = { progress },
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape),
        color = color,
        trackColor = MaterialTheme.colorScheme.surfaceVariant,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

@Composable
internal fun CategoryFilterRow(
    selectedCategory: BadgeCategory?,
    onCategorySelected: (BadgeCategory?) -> Unit,
    modifier: Modifier = Modifier,
) {
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(
        modifier = modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
    ) {
        PhoenixFilterPill(
            label = stringResource(Res.string.label_all),
            selected = selectedCategory == null,
            onClick = { onCategorySelected(null) },
            role = Role.RadioButton,
        )
        BadgeCategory.entries.forEach { category ->
            PhoenixFilterPill(
                label = category.displayName,
                selected = selectedCategory == category,
                onClick = { onCategorySelected(category) },
                role = Role.RadioButton,
            )
        }
    }
}

@Composable
internal fun BadgeCard(badgeWithProgress: BadgeWithProgress, onClick: (() -> Unit)?) {
    val badge = badgeWithProgress.badge
    val isEarned = badgeWithProgress.isEarned
    val isSecret = badge.isSecret && !isEarned
    val colors = MaterialTheme.colorScheme
    val tierColor = Color(badge.tier.colorHex.toInt())

    val secretLockedContentDescription = stringResource(Res.string.badges_cd_secret_locked)
    val cardModifier = Modifier
        .fillMaxWidth()
        .alpha(if (isEarned) 1f else 0.72f)
        .let { base ->
            if (isSecret) {
                base.semantics(mergeDescendants = true) {
                    contentDescription = secretLockedContentDescription
                }
            } else {
                base
            }
        }
    // The tier shows as a thin outline once the badge is earned.
    val border = if (isEarned) BorderStroke(1.dp, tierColor) else null

    val cardContent: @Composable () -> Unit = {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (isEarned) colors.primary.copy(alpha = 0.22f) else colors.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isEarned) getBadgeIcon(badge.iconResource) else Icons.Default.Lock,
                    contentDescription = null,
                    tint = if (isEarned) colors.primary else colors.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            }

            Text(
                text = if (isSecret) "???" else badge.name,
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            // A secret badge shows an empty bar so its progress stays hidden.
            val progress = when {
                isEarned -> 1f
                isSecret -> 0f
                else -> badgeWithProgress.progressPercent
            }
            ProgressBar(progress, if (isEarned) AccessibilityTheme.colors.success else colors.primary, 4.dp)

            Box(modifier = Modifier.heightIn(min = 16.dp), contentAlignment = Alignment.Center) {
                if (isEarned) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = stringResource(Res.string.cd_earned),
                        tint = AccessibilityTheme.colors.success,
                        modifier = Modifier.size(16.dp),
                    )
                } else if (!isSecret) {
                    Text(
                        text = "${(badgeWithProgress.progressPercent * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = cardModifier,
            shape = MaterialTheme.shapes.small,
            color = colors.surfaceContainer,
            contentColor = colors.onSurface,
            border = border,
            content = cardContent,
        )
    } else {
        Surface(
            modifier = cardModifier,
            shape = MaterialTheme.shapes.small,
            color = colors.surfaceContainer,
            contentColor = colors.onSurface,
            border = border,
            content = cardContent,
        )
    }
}

@Composable
internal fun BadgeDetailDialog(
    badgeWithProgress: BadgeWithProgress,
    weightUnit: WeightUnit = WeightUnit.KG,
    onDismiss: () -> Unit,
) {
    val badge = badgeWithProgress.badge
    val isEarned = badgeWithProgress.isEarned
    val isSecretLocked = badge.isSecret && !isEarned
    val colors = MaterialTheme.colorScheme
    val tier = if (isSecretLocked) stringResource(Res.string.badges_locked) else badge.tier.displayName
    val category = if (isSecretLocked) stringResource(Res.string.badges_secret_category) else badge.category.displayName

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceContainerHigh,
        text = {
            PhoenixFlatCard(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(if (isEarned) colors.primary.copy(alpha = 0.22f) else colors.surfaceContainerHigh),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isSecretLocked) Icons.Default.Lock else getBadgeIcon(badge.iconResource),
                            contentDescription = null,
                            tint = if (isEarned) colors.primary else colors.onSurfaceVariant,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    Text(
                        text = if (isSecretLocked) stringResource(Res.string.badges_secret_title) else badge.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    PhoenixMutedText("$tier • $category", textAlign = TextAlign.Center)
                    Text(
                        text = if (isSecretLocked) {
                            stringResource(Res.string.badges_secret_keep_training)
                        } else {
                            badge.description
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color = colors.onSurfaceVariant,
                    )

                    // Progress (hidden for unearned secret badges to prevent leaking requirements)
                    if (!isEarned && !isSecretLocked) {
                        Text(
                            text = stringResource(Res.string.badges_progress_label),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurfaceVariant,
                        )
                        ProgressBar(badgeWithProgress.progressPercent, colors.primary, 8.dp)
                        Text(
                            text = badge.getProgressDescription(badgeWithProgress.currentProgress, weightUnit),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        )
                    } else if (isEarned) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = AccessibilityTheme.colors.success,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(Res.string.badges_earned_badge),
                                style = MaterialTheme.typography.labelLarge,
                                color = AccessibilityTheme.colors.success,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            PhoenixDialogButton(
                label = stringResource(Res.string.action_close),
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                style = PhoenixDialogButtonStyle.Secondary,
            )
        },
    )
}
