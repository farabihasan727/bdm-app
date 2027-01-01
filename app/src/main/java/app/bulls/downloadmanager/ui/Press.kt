package app.bulls.downloadmanager.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import app.bulls.downloadmanager.data.MotionStyle

/** Gives way under the finger and springs back. Only drawn, so nothing around it moves. */
@Composable
fun Modifier.givesWay(source: InteractionSource): Modifier {
    val isPressed by source.collectIsPressedAsState()
    val least = when (Motion.style) {
        MotionStyle.OFF -> 1f
        MotionStyle.CALM -> 0.96f
        MotionStyle.PLAYFUL -> 0.88f
    }
    val scale = animateFloatAsState(if (isPressed) least else 1f, Motion.lively(), label = "press")
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}
