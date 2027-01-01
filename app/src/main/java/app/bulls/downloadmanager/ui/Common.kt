package app.bulls.downloadmanager.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.browser.TabManager
import app.bulls.downloadmanager.data.MotionStyle

@Composable
fun AppIcon(@DrawableRes id: Int, description: String?, modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color = LocalContentColor.current) {
    Icon(painterResource(id), description, modifier.size(size), tint)
}

@Composable
fun AppIconButton(@DrawableRes id: Int, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    IconButton(onClick = onClick, enabled = enabled, interactionSource = touch) { AppIcon(id, description, Modifier.givesWay(touch)) }
}

/** A button with a smaller icon for the slim toolbar. The area that reacts to a finger is 48 dp, as large as everywhere. */
@Composable
fun SlimIconButton(@DrawableRes id: Int, description: String, tint: Color = LocalContentColor.current, width: Dp = 48.dp, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    IconButton(onClick = onClick, modifier = Modifier.size(width, 48.dp), interactionSource = touch) { AppIcon(id, description, Modifier.givesWay(touch), 22.dp, tint) }
}

/** The number of tabs in a small rounded square. */
@Composable
fun TabCount(count: Int) {
    // A small jump when a tab comes or goes.
    val scale = remember { Animatable(1f) }
    var before by remember { mutableIntStateOf(count) }
    LaunchedEffect(count) {
        if (count != before && Motion.style != MotionStyle.OFF) {
            scale.snapTo(if (count > before) 1.3f else 0.75f)
            before = count
            scale.animateTo(1f, Motion.lively())
        }
        before = count
    }
    Box(Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value }.size(22.dp).border(1.5.dp, LocalContentColor.current, MaterialTheme.shapes.extraSmall), contentAlignment = Alignment.Center) {
        Text("${count.coerceAtMost(99)}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun EmptyState(@DrawableRes icon: Int, title: String, body: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppIcon(icon, null, size = 48.dp, tint = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** The pages of the window this is in: those of the browser, or those of one web app. */
val LocalTabs = staticCompositionLocalOf<TabManager> { Graph.tabs }
