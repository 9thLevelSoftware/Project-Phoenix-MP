package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.Res
import projectphoenix.shared.generated.resources.trends_moving_message
import projectphoenix.shared.generated.resources.trends_moving_title

/**
 * Tells users one release ahead that the trend views leave the phone app. Remove it together
 * with those views. It deliberately has no link and no price: neither store allows the app to
 * steer users to a web purchase.
 */
@Composable
fun TrendsMovingNotice(modifier: Modifier = Modifier) {
    PhoenixFlatCard(modifier = modifier.fillMaxWidth()) {
        PhoenixSectionTitle(stringResource(Res.string.trends_moving_title))
        PhoenixMutedText(stringResource(Res.string.trends_moving_message))
    }
}
