package app.bulls.downloadmanager.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bulls.downloadmanager.util.Room

/** Text on one line. It gets a little smaller where it would be cut off otherwise. */
@Composable
internal fun OneLine(text: String, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current) {
    BasicText(
        text,
        modifier,
        style.copy(color = LocalContentColor.current),
        maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp),
    )
}

/** How many pixels the longest of [texts] needs on one line. */
@Composable
internal fun widestOf(texts: List<String>, style: TextStyle): Int {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(texts, style, density) { texts.maxOfOrNull { measurer.measure(it, style, maxLines = 1).size.width } ?: 0 }
}

/** Tabs with words on them. When the words have no room next to each other, the row can be moved sideways. */
@Composable
internal fun WordTabs(words: List<String>, chosen: Int, color: Color = TabRowDefaults.primaryContainerColor, onChoose: (Int) -> Unit) {
    val style = MaterialTheme.typography.titleSmall
    val widest = widestOf(words, style) + with(LocalDensity.current) { TAB_EDGES.roundToPx() }
    val tabs = @Composable { words.forEachIndexed { index, word -> Tab(index == chosen, { onChoose(index) }, text = { Text(word, maxLines = 1, softWrap = false) }) } }
    BoxWithConstraints {
        if (Room.fits(constraints.maxWidth, widest, words.size)) PrimaryTabRow(chosen, containerColor = color, tabs = tabs)
        else PrimaryScrollableTabRow(chosen, containerColor = color, edgePadding = 0.dp, minTabWidth = Dp.Hairline, tabs = tabs)
    }
}

/** What Material leaves free on both sides of the word on a tab. */
private val TAB_EDGES = 32.dp
