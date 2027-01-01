package app.bulls.downloadmanager.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.BrowserTab
import app.bulls.downloadmanager.browser.SavedPage
import app.bulls.downloadmanager.browser.StartSite
import app.bulls.downloadmanager.browser.StartSites
import app.bulls.downloadmanager.data.MotionStyle
import app.bulls.downloadmanager.util.hostOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

private class StartContent(val last: List<SavedPage>, val sites: List<StartSite>)

/**
 * What a new tab shows. The bar below is the one place to type, so there is no second search field here. What is used
 * most stands lowest, close to the thumb.
 */
@Composable
fun StartPage(tab: BrowserTab, /** What the floating bar covers at the lower end. */ covered: Dp, onHistory: () -> Unit) {
    // Nothing of the user's own pages shows up in an incognito tab.
    val content = if (tab.incognito) StartContent(emptyList(), StartSites.usual) else rememberContent() ?: return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = maxHeight
        val columns = if (maxWidth >= 600.dp) 8 else 4
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = height).padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 16.dp + covered),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { if (tab.incognito) IncognitoNote() else Bull() }
            Column(Modifier.widthIn(max = 720.dp).padding(top = 24.dp)) {
                if (content.last.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Title("Last visited", Modifier.weight(1f))
                        TextButton(onClick = onHistory) { Text("All history") }
                    }
                    content.last.forEach { LastPage(it) }
                    Spacer(Modifier.height(20.dp))
                }
                content.sites.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { SiteTile(it, Modifier.weight(1f)) }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** Null until it is known, so that nothing jumps when it arrives. */
@Composable
private fun rememberContent(): StartContent? {
    val content by remember {
        val dao = Graph.database.browser()
        combine(dao.bookmarks(), dao.history()) { bookmarks, history ->
            val pages = history.map { SavedPage(it.url, it.title) }
            StartContent(StartSites.lastPages(pages), StartSites.pick(bookmarks.map { SavedPage(it.url, it.title) }, pages, StartSites.usual))
        }.flowOn(Dispatchers.Default)
    }.collectAsState(initial = null)
    return content
}

@Composable
private fun Title(text: String, modifier: Modifier) =
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)

private val FIRE = Color(0xFFFF8A1F)

/** The sign of the browser, in the light of its own fire, whatever colours the app has. */
@Composable
private fun Bull() {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Image(
            painterResource(R.drawable.logo),
            null,
            // The name gets its room first, and the logo what is left.
            Modifier.weight(1f, fill = false).drawWithContent {
                // With little room, as beside the keyboard, a tiny logo would look like dirt on the screen.
                if (size.minDimension < 48.dp.toPx()) return@drawWithContent
                val reach = size.minDimension * 1.5f
                drawCircle(Brush.radialGradient(listOf(FIRE.copy(alpha = 0.34f), FIRE.copy(alpha = 0.1f), Color.Transparent), center, reach), reach, center)
                drawContent()
            }.sizeIn(maxWidth = 104.dp, maxHeight = 104.dp).aspectRatio(1f).popsIn(),
        )
        Text("Bull Browser Beta", Modifier.onlyWhole(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, maxLines = 1)
    }
}

/** Leaves something out where it would be cut off at the bottom. */
private fun Modifier.onlyWhole(): Modifier = layout { measurable, room ->
    val whole = measurable.measure(room.copy(maxHeight = Constraints.Infinity))
    if (whole.height > room.maxHeight) layout(0, 0) {} else layout(whole.width, whole.height) { whole.place(0, 0) }
}

@Composable
private fun IncognitoNote() = Column(Modifier.widthIn(max = 420.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
    AppIcon(R.drawable.ic_incognito, null, size = 72.dp, tint = MaterialTheme.colorScheme.primary)
    Text("Incognito tab", style = MaterialTheme.typography.headlineSmall)
    Text(
        "Pages, cookies and forms from this tab are deleted when you close your incognito tabs. Files you download stay on the phone.",
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun LastPage(page: SavedPage) {
    val site = hostOf(page.url).removePrefix("www.")
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(role = Role.Button) { Graph.tabs.load(page.url) }.padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SitePicture(page.url, site, 40.dp)
        Column(Modifier.weight(1f)) {
            Text(page.title.ifBlank { site }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(site, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SiteTile(site: StartSite, modifier: Modifier) {
    Column(
        modifier.clip(MaterialTheme.shapes.large).clickable(role = Role.Button) { Graph.tabs.load(site.url) }.padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SitePicture(site.url, site.name, 56.dp)
        Text(site.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The site's own icon once it was visited, and its first letter before that. Nothing is fetched only for this picture. */
@Composable
internal fun SitePicture(url: String, name: String, size: Dp) {
    val colors = MaterialTheme.colorScheme
    val icon by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, url) { value = Graph.tabs.thumbnails.iconOf(url)?.asImageBitmap() }
    Box(Modifier.size(size).background(colors.surfaceContainerHigh, MaterialTheme.shapes.large), contentAlignment = Alignment.Center) {
        val picture = icon
        if (picture != null) Image(picture, null, Modifier.size(size / 2).clip(MaterialTheme.shapes.extraSmall))
        else Text(name.take(1).uppercase(), style = if (size > 48.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium, color = colors.primary)
    }
}

/** Grows into its place once. */
@Composable
private fun Modifier.popsIn(): Modifier {
    val scale = remember { Animatable(if (Motion.style == MotionStyle.OFF) 1f else 0.7f) }
    LaunchedEffect(Unit) { scale.animateTo(1f, Motion.lively()) }
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}
