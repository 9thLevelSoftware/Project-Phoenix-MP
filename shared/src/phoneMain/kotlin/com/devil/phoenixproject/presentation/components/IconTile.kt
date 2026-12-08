package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun IconTile(
    icon: ImageVector,
    color: Color,
    contentDescription: String? = null,
    size: Dp = 48.dp,
) {
    val shape = if (size >= 44.dp) MaterialTheme.shapes.medium else MaterialTheme.shapes.small
    Box(
        modifier = Modifier
            .size(size)
            .background(color.copy(alpha = 0.16f), shape)
            .border(1.dp, color.copy(alpha = 0.32f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = lerp(color, MaterialTheme.colorScheme.onSurface, 0.35f), modifier = Modifier.size(size / 2))
    }
}
