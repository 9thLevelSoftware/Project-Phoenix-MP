package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devil.phoenixproject.presentation.components.PhoenixButton
import com.devil.phoenixproject.presentation.components.PhoenixButtonStyle
import com.devil.phoenixproject.presentation.components.PhoenixFlatCard
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.util.isCompactAccessibilityLayout
import com.devil.phoenixproject.ui.theme.AccessibilityTheme
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.eula_accept_button
import projectphoenix.shared.generated.resources.eula_age_certification
import projectphoenix.shared.generated.resources.eula_app_name_label
import projectphoenix.shared.generated.resources.eula_confirm_age_to_continue
import projectphoenix.shared.generated.resources.eula_developer_label
import projectphoenix.shared.generated.resources.eula_developer_name
import projectphoenix.shared.generated.resources.eula_end_of_agreement
import projectphoenix.shared.generated.resources.eula_must_accept
import projectphoenix.shared.generated.resources.eula_scroll_down_prompt
import projectphoenix.shared.generated.resources.eula_scroll_to_continue
import projectphoenix.shared.generated.resources.eula_section_affiliation_body
import projectphoenix.shared.generated.resources.eula_section_affiliation_bullet_1
import projectphoenix.shared.generated.resources.eula_section_affiliation_bullet_2
import projectphoenix.shared.generated.resources.eula_section_affiliation_title
import projectphoenix.shared.generated.resources.eula_section_arbitration_body
import projectphoenix.shared.generated.resources.eula_section_arbitration_title
import projectphoenix.shared.generated.resources.eula_section_arbitration_waiver
import projectphoenix.shared.generated.resources.eula_section_indemnification_body
import projectphoenix.shared.generated.resources.eula_section_indemnification_title
import projectphoenix.shared.generated.resources.eula_section_liability_body
import projectphoenix.shared.generated.resources.eula_section_liability_title
import projectphoenix.shared.generated.resources.eula_section_medical_body
import projectphoenix.shared.generated.resources.eula_section_medical_title
import projectphoenix.shared.generated.resources.eula_section_risk_assumption
import projectphoenix.shared.generated.resources.eula_section_risk_bullet_1
import projectphoenix.shared.generated.resources.eula_section_risk_bullet_2
import projectphoenix.shared.generated.resources.eula_section_risk_highlight
import projectphoenix.shared.generated.resources.eula_section_risk_intro
import projectphoenix.shared.generated.resources.eula_section_risk_title
import projectphoenix.shared.generated.resources.eula_section_warranty_body
import projectphoenix.shared.generated.resources.eula_section_warranty_title
import projectphoenix.shared.generated.resources.eula_title
import projectphoenix.shared.generated.resources.nav_app_fallback
import projectphoenix.shared.generated.resources.Res

internal const val EULA_SCROLL_TAG = "eula-scroll"

/**
 * Full-screen EULA acceptance screen.
 *
 * Features:
 * - Scroll-to-accept: Accept button is disabled until user scrolls to bottom
 * - Age gate: Checkbox certifying user is 18+ years old
 * - Full EULA text with proper legal formatting
 *
 * @param onAccept Callback when user accepts the EULA
 */
@Composable
fun EulaScreen(
    onAccept: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var ageConfirmed by rememberSaveable { mutableStateOf(false) }
    var hasScrolledToBottom by rememberSaveable { mutableStateOf(false) }

    val scrollState = rememberScrollState()

    // Latch scroll completion once the user reaches the bottom so slight scroll-up
    // does not re-disable Continue.
    LaunchedEffect(scrollState.value, scrollState.maxValue) {
        if (!hasScrolledToBottom &&
            (scrollState.maxValue == 0 || scrollState.value >= scrollState.maxValue - 50)
        ) {
            hasScrolledToBottom = true
        }
    }

    val canAccept = ageConfirmed && hasScrolledToBottom

    // The title string is the agreement name, a line break, then what it covers.
    val title = stringResource(Res.string.eula_title)

    PhoenixScreenBackground(modifier = modifier) {
        BoxWithConstraints(
            modifier = Modifier
                .widthIn(max = PhoenixScreenDefaults.MaxContentWidth)
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = PhoenixScreenDefaults.HorizontalPadding),
        ) {
            val isShort = maxHeight < 520.dp
            // Give the agreement the room on short screens and with large text.
            val isTight = isShort || isCompactAccessibilityLayout()
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = if (isTight) 8.dp else 24.dp),
                verticalArrangement = Arrangement.spacedBy(
                    if (isTight) 8.dp else PhoenixScreenDefaults.SectionSpacing,
                ),
            ) {
                Column {
                    Text(
                        text = title.substringBefore('\n').trim(),
                        style = if (isTight) {
                            MaterialTheme.typography.titleMedium
                        } else {
                            MaterialTheme.typography.titleLarge
                        },
                        fontWeight = FontWeight.Bold,
                    )
                    if ('\n' in title) {
                        PhoenixMutedText(title.substringAfter('\n').trim())
                    }
                }

                // Scrollable EULA content, with the scroll hint pinned under it
                PhoenixFlatCard(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(if (isTight) 12.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(scrollState)
                            .testTag(EULA_SCROLL_TAG),
                    ) {
                        EulaContent()

                        Spacer(modifier = Modifier.height(16.dp))
                        PhoenixMutedText(
                            stringResource(Res.string.eula_end_of_agreement),
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                    }

                    // Shown until the user scrolls to the bottom
                    if (!hasScrolledToBottom) {
                        Text(
                            text = stringResource(Res.string.eula_scroll_down_prompt),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                // Age confirmation: the whole row is the checkbox target
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = ageConfirmed,
                            role = Role.Checkbox,
                            onValueChange = { ageConfirmed = it },
                        )
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Checkbox(
                        checked = ageConfirmed,
                        onCheckedChange = null, // Row's toggleable handles semantics and clicks
                    )
                    Text(
                        text = stringResource(Res.string.eula_age_certification),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                }

                PhoenixButton(
                    label = stringResource(
                        when {
                            canAccept -> Res.string.eula_accept_button
                            !hasScrolledToBottom -> Res.string.eula_scroll_to_continue
                            else -> Res.string.eula_confirm_age_to_continue
                        },
                    ),
                    onClick = onAccept,
                    enabled = canAccept,
                    style = PhoenixButtonStyle.Primary,
                    height = if (isTight) 56.dp else null,
                    modifier = Modifier.fillMaxWidth(),
                )

                PhoenixMutedText(
                    stringResource(Res.string.eula_must_accept),
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * The full EULA content formatted for display.
 */
@Composable
private fun EulaContent() {
    // Capture theme colors here — needed inside buildAnnotatedString lambdas (non-@Composable scope)
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val onSurface = MaterialTheme.colorScheme.onSurface
    val errorColor = AccessibilityTheme.colors.error

    val appNameLabel = stringResource(Res.string.eula_app_name_label)
    val appTitle = stringResource(Res.string.nav_app_fallback)
    val developerLabel = stringResource(Res.string.eula_developer_label)
    val developerName = stringResource(Res.string.eula_developer_name)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // App info header
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = onSurfaceVariant)) {
                    append(appNameLabel)
                }
                withStyle(SpanStyle(color = onSurface, fontWeight = FontWeight.Bold)) {
                    append(appTitle)
                }
                append("\n")
                withStyle(SpanStyle(color = onSurfaceVariant)) {
                    append(developerLabel)
                }
                withStyle(SpanStyle(color = onSurface, fontWeight = FontWeight.Bold)) {
                    append(developerName)
                }
            },
            style = MaterialTheme.typography.bodySmall,
        )

        HorizontalDivider(color = onSurfaceVariant.copy(alpha = 0.3f))

        // Section 1: Medical Warning
        EulaSection(
            number = "1",
            title = stringResource(Res.string.eula_section_medical_title),
            content = stringResource(Res.string.eula_section_medical_body),
            isWarning = true,
        )

        // Section 2: Assumption of Risk
        EulaSection(
            number = "2",
            title = stringResource(Res.string.eula_section_risk_title),
            content = null,
            isWarning = true,
        )
        Text(
            text = stringResource(Res.string.eula_section_risk_highlight),
            style = MaterialTheme.typography.bodySmall.copy(
                color = errorColor,
                fontWeight = FontWeight.Bold,
            ),
        )
        Text(
            text = stringResource(Res.string.eula_section_risk_intro),
            style = MaterialTheme.typography.bodySmall.copy(color = onSurface),
        )
        BulletPoint(stringResource(Res.string.eula_section_risk_bullet_1))
        BulletPoint(stringResource(Res.string.eula_section_risk_bullet_2))
        Text(
            text = stringResource(Res.string.eula_section_risk_assumption),
            style = MaterialTheme.typography.bodySmall.copy(
                color = errorColor,
                fontWeight = FontWeight.Bold,
            ),
        )

        // Section 3: No Affiliation
        EulaSection(
            number = "3",
            title = stringResource(Res.string.eula_section_affiliation_title),
            content = null,
        )
        Text(
            text = stringResource(Res.string.eula_section_affiliation_body),
            style = MaterialTheme.typography.bodySmall.copy(
                color = onSurface,
                fontWeight = FontWeight.Bold,
            ),
        )
        BulletPoint(stringResource(Res.string.eula_section_affiliation_bullet_1))
        BulletPoint(stringResource(Res.string.eula_section_affiliation_bullet_2))

        // Section 4: Disclaimer of Warranties
        EulaSection(
            number = "4",
            title = stringResource(Res.string.eula_section_warranty_title),
            content = stringResource(Res.string.eula_section_warranty_body),
            isAllCaps = true,
        )

        // Section 5: Limitation of Liability
        EulaSection(
            number = "5",
            title = stringResource(Res.string.eula_section_liability_title),
            content = stringResource(Res.string.eula_section_liability_body),
            isAllCaps = true,
        )

        // Section 6: Indemnification
        EulaSection(
            number = "6",
            title = stringResource(Res.string.eula_section_indemnification_title),
            content = stringResource(Res.string.eula_section_indemnification_body),
        )

        // Section 7: Arbitration
        EulaSection(
            number = "7",
            title = stringResource(Res.string.eula_section_arbitration_title),
            content = null,
        )
        Text(
            text = stringResource(Res.string.eula_section_arbitration_body),
            style = MaterialTheme.typography.bodySmall.copy(color = onSurface),
        )
        Text(
            text = stringResource(Res.string.eula_section_arbitration_waiver),
            style = MaterialTheme.typography.bodySmall.copy(
                color = errorColor,
                fontWeight = FontWeight.Bold,
            ),
        )
    }
}

/**
 * A single EULA section with number, title, and content.
 */
@Composable
private fun EulaSection(
    number: String,
    title: String,
    content: String?,
    isWarning: Boolean = false,
    isAllCaps: Boolean = false,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "$number. $title".uppercase(),
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                color = if (isWarning) AccessibilityTheme.colors.error else MaterialTheme.colorScheme.onSurface,
            ),
        )
        if (content != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = content,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = if (isAllCaps) FontWeight.Medium else FontWeight.Normal,
                ),
            )
        }
    }
}

/**
 * A bullet point item.
 */
@Composable
private fun BulletPoint(text: String) {
    val style = MaterialTheme.typography.bodySmall
    val color = MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text = "•", style = style, color = color)
        Text(text = text, style = style, color = color)
    }
}
