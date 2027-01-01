package app.bulls.downloadmanager.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier

// Material's buttons are always round at the ends. These have the corners that the user has chosen.

@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val touch = remember { MutableInteractionSource() }
    androidx.compose.material3.Button(onClick, modifier.givesWay(touch), enabled, MaterialTheme.pill, colors, contentPadding = contentPadding, interactionSource = touch, content = content)
}

@Composable
fun FilledTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val touch = remember { MutableInteractionSource() }
    androidx.compose.material3.FilledTonalButton(onClick, modifier.givesWay(touch), enabled, MaterialTheme.pill, colors, contentPadding = contentPadding, interactionSource = touch, content = content)
}
