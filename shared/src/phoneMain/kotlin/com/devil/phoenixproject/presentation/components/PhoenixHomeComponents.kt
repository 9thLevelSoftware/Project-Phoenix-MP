package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.ui.theme.screenBackgroundBrush

/*
 * Building blocks of the Home screen's visual language, for screens realigned to it.
 * Flat surfaces on the gradient backdrop: no card borders or elevation.
 */

/** Layout measurements shared by screens that follow the Home screen. */
object PhoenixScreenDefaults {
    val MaxContentWidth = 720.dp
    val HorizontalPadding = 20.dp
    val SectionSpacing = 14.dp
    val RowSpacing = 8.dp
    val ContentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 24.dp)
}

internal const val SELECTED_FILL_ALPHA = 0.22f
private const val DISABLED_ALPHA = 0.38f
private const val BORDER_ALPHA = 0.65f

val PhoenixActionShape: Shape = RoundedCornerShape(18.dp)
val PhoenixPrimaryActionShape: Shape = RoundedCornerShape(24.dp)
internal val PhoenixSegmentShape: Shape = RoundedCornerShape(14.dp)

@Composable
internal fun controlBorderColor(): Color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = BORDER_ALPHA)

/** Full-screen gradient backdrop. Content is centred horizontally and inked for the theme. */
@Composable
fun PhoenixScreenBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Box(
            modifier = modifier.fillMaxSize().background(screenBackgroundBrush()),
            contentAlignment = Alignment.TopCenter,
            content = content,
        )
    }
}

@Composable
fun PhoenixSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.padding(bottom = 8.dp),
    )
}

/** One muted line: screen intros, empty states and captions. */
@Composable
fun PhoenixMutedText(text: String, modifier: Modifier = Modifier, textAlign: TextAlign? = null) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = textAlign,
        modifier = modifier,
    )
}

@Composable
fun PhoenixRowSurface(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    shape: Shape = MaterialTheme.shapes.small,
    content: @Composable () -> Unit,
) {
    val color = MaterialTheme.colorScheme.surfaceContainer
    val contentColor = MaterialTheme.colorScheme.onSurface
    val rowModifier = modifier.fillMaxWidth()
    if (onClick == null) {
        Surface(modifier = rowModifier, color = color, contentColor = contentColor, shape = shape, content = content)
    } else {
        Surface(
            onClick = onClick,
            modifier = rowModifier,
            enabled = enabled,
            color = color,
            contentColor = contentColor,
            shape = shape,
            content = content,
        )
    }
}

/** The 8dp status or accent dot at the start of an activity row. */
@Composable
fun PhoenixStatusDot(color: Color, modifier: Modifier = Modifier) {
    Box(modifier = modifier.size(8.dp).clip(CircleShape).background(color))
}

/** A list entry: accent dot or icon, a title and up to a few single-line details. */
@Composable
fun PhoenixActivityRow(
    title: String,
    modifier: Modifier = Modifier,
    details: List<String> = emptyList(),
    dotColor: Color? = MaterialTheme.colorScheme.primary,
    leadingIcon: ImageVector? = null,
    showChevron: Boolean = false,
    onClick: (() -> Unit)? = null,
    titleMaxLines: Int = 1,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    PhoenixRowSurface(modifier = modifier, onClick = onClick) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
            } else if (dotColor != null) {
                PhoenixStatusDot(dotColor)
                Spacer(Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                RowTitle(title, titleMaxLines)
                details.forEach { RowDetail(it) }
            }
            trailing?.invoke(this)
            if (showChevron) {
                Spacer(Modifier.width(8.dp))
                RowEndIcon(Icons.Default.ChevronRight)
            }
        }
    }
}

/** A tappable row that opens something: icon, title, optional detail and an end icon. */
@Composable
fun PhoenixNavRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    leadingIcon: ImageVector? = null,
    endIcon: ImageVector? = Icons.Default.ChevronRight,
    enabled: Boolean = true,
    destructive: Boolean = false,
    leadingTint: Color? = null,
) {
    val ink = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.62f)
        destructive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }
    PhoenixRowSurface(
        modifier = modifier,
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            modifier = Modifier.heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, tint = leadingTint ?: ink, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = ink)
                if (detail != null) PhoenixMutedText(detail)
            }
            if (endIcon != null) {
                Spacer(Modifier.width(8.dp))
                RowEndIcon(endIcon)
            }
        }
    }
}

@Composable
private fun RowTitle(text: String, maxLines: Int = 1) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun RowDetail(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun RowEndIcon(icon: ImageVector) {
    Icon(
        icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(18.dp),
    )
}

/** A card that groups related rows and controls. */
@Composable
fun PhoenixGroupCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(14.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
    content: @Composable ColumnScope.() -> Unit,
) {
    PhoenixCardSurface(MaterialTheme.colorScheme.surfaceContainer, modifier, contentPadding, verticalArrangement, content)
}

/** A static summary card, one step lighter than [PhoenixGroupCard]. */
@Composable
fun PhoenixFlatCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit,
) {
    PhoenixCardSurface(
        MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier,
        contentPadding,
        verticalArrangement,
        content,
    )
}

@Composable
private fun PhoenixCardSurface(
    color: Color,
    modifier: Modifier,
    contentPadding: PaddingValues,
    verticalArrangement: Arrangement.Vertical,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = color,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(contentPadding),
            verticalArrangement = verticalArrangement,
            content = content,
        )
    }
}

enum class PhoenixButtonStyle { Primary, Secondary, Destructive }

/**
 * Button in the Home action shapes for the cases [AnimatedActionButton] does not cover:
 * a progress state, a destructive action, or sharing a line with another control.
 * It takes only the width its modifier gives it. [height] overrides the standard minimum height.
 * [leading] draws a custom mark, such as a provider logo, in place of [icon].
 */
@Composable
fun PhoenixButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: PhoenixButtonStyle = PhoenixButtonStyle.Secondary,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
    height: Dp? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val primary = style == PhoenixButtonStyle.Primary
    val ink = when (style) {
        PhoenixButtonStyle.Primary -> colors.onPrimary
        PhoenixButtonStyle.Secondary -> colors.onSurface
        PhoenixButtonStyle.Destructive -> colors.error
    }
    val active = enabled && !loading
    val border = when {
        primary -> null
        !active -> BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.35f))
        style == PhoenixButtonStyle.Destructive -> BorderStroke(1.dp, colors.error)
        else -> BorderStroke(1.dp, controlBorderColor())
    }
    val minHeight = height ?: phoenixActionHeight(primary)
    val iconGap = if (primary) 10.dp else 8.dp
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = minHeight),
        enabled = active,
        shape = if (primary) PhoenixPrimaryActionShape else PhoenixActionShape,
        border = border,
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = if (primary) 3.dp else 0.dp,
            disabledElevation = 0.dp,
        ),
        contentPadding = PaddingValues(horizontal = if (primary) 18.dp else 12.dp, vertical = 8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (primary) colors.primary else colors.surfaceContainerHigh,
            contentColor = ink,
            disabledContainerColor = colors.surfaceVariant.copy(alpha = 0.55f),
            disabledContentColor = colors.onSurfaceVariant.copy(alpha = 0.62f),
        ),
    ) {
        val iconSize = if (primary) 28.dp else 22.dp
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(iconSize),
                strokeWidth = 2.dp,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.width(iconGap))
        } else if (leading != null) {
            leading()
            Spacer(Modifier.width(iconGap))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(iconSize))
            Spacer(Modifier.width(iconGap))
        }
        Text(
            label,
            style = if (primary) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
            fontWeight = if (primary) FontWeight.Bold else FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
    }
}

/** The bordered track behind a row of segments. */
@Composable
internal fun Modifier.phoenixSegmentTrack(): Modifier = this
    .clip(PhoenixActionShape)
    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
    .border(1.dp, controlBorderColor(), PhoenixActionShape)
    .padding(4.dp)

/** Fill behind a segment: a primary tint when selected. */
@Composable
internal fun phoenixSegmentFill(selected: Boolean): Color =
    if (selected) MaterialTheme.colorScheme.primary.copy(alpha = SELECTED_FILL_ALPHA) else Color.Transparent

/** Single-choice selector. Each segment is a 48dp target around a 40dp highlight. */
@Composable
fun <T> PhoenixSegmentedControl(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Surface(
        modifier = modifier.fillMaxWidth().alpha(if (enabled) 1f else DISABLED_ALPHA),
        shape = PhoenixActionShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, controlBorderColor()),
    ) {
        Row(modifier = Modifier.padding(horizontal = 4.dp).selectableGroup()) {
            options.forEach { option ->
                val isSelected = option == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .selectable(
                            selected = isSelected,
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = { onSelect(option) },
                        )
                        .padding(vertical = 4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 40.dp)
                            .clip(PhoenixSegmentShape)
                            .background(
                                if (isSelected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = SELECTED_FILL_ALPHA)
                                } else {
                                    Color.Transparent
                                },
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label(option),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

/** Filter pill, 40dp tall inside a 48dp touch target. */
@Composable
fun PhoenixFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconContentDescription: String? = null,
    dotColor: Color? = null,
    role: Role = Role.Checkbox,
    maxLines: Int = 1,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clip(CircleShape)
            .selectable(selected = selected, enabled = enabled, role = role, onClick = onClick)
            .padding(vertical = 4.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = if (selected) colors.primary.copy(alpha = SELECTED_FILL_ALPHA) else colors.surfaceContainerHigh,
            contentColor = if (selected) colors.primary else colors.onSurfaceVariant,
            border = BorderStroke(1.dp, if (selected) Color.Transparent else controlBorderColor()),
        ) {
            Row(
                modifier = Modifier.heightIn(min = 40.dp).padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (dotColor != null) PhoenixStatusDot(dotColor)
                if (icon != null) {
                    Icon(icon, contentDescription = iconContentDescription, modifier = Modifier.size(18.dp))
                }
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = maxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Colours for an `OutlinedTextField` shaped with [PhoenixActionShape]. */
@Composable
fun phoenixTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    errorContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    unfocusedBorderColor = controlBorderColor(),
)
