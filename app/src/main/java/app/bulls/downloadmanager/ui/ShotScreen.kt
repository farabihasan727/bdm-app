package app.bulls.downloadmanager.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.print.PrintManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.graphics.createBitmap
import androidx.core.view.WindowCompat
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.browser.BrowserTab
import app.bulls.downloadmanager.capture.CropBox
import app.bulls.downloadmanager.capture.PageShooter
import app.bulls.downloadmanager.capture.Shot
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ShotTool(val label: String, val icon: Int) { CROP("Crop", R.drawable.ic_crop), DRAW("Draw", R.drawable.ic_edit), HIDE("Hide", R.drawable.ic_eye_off) }

/** Something that was put on the picture. All numbers are pixels of the picture. */
private sealed interface Mark {
    class Line(val points: List<Offset>, val color: Color, val width: Float) : Mark
    class Cover(val from: Offset, val to: Offset) : Mark
}

/** One state of the editor. Undo goes back to the one before. */
private data class Work(val marks: List<Mark>, val crop: CropBox)

private val PENS = listOf(Color(0xFFE53935), Color(0xFFFFC107), Color(0xFF1E88E5), Color(0xFF43A047), Color.Black, Color.White)

/** The choice of what to take. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenshotSheet(tab: BrowserTab, shooter: PageShooter, close: () -> Unit) {
    val activity = LocalActivity.current
    val view = tab.reader?.view ?: tab.webView
    val name = tab.title.ifBlank { tab.pageHost }
    ModalBottomSheet(onDismissRequest = close) {
        Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
            Text("Screenshot", Modifier.padding(start = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.titleLarge)
            if (view == null) Text("Open a page first.", Modifier.padding(8.dp)) else Tools(
                listOf(
                    Tool("This screen", R.drawable.ic_screenshot) { shooter.screen(view, name) },
                    Tool("Whole page", R.drawable.ic_document) { shooter.whole(view, name) },
                    Tool("PDF or print", R.drawable.ic_file) {
                        val title = name.ifBlank { "Page" }
                        val printing = activity?.getSystemService(Context.PRINT_SERVICE) as? PrintManager
                        if (printing == null) Graph.tabs.message = "This phone cannot print or make PDF files." else printing.print(title, view.createPrintDocumentAdapter(title), null)
                    },
                ),
                close,
            )
        }
    }
}

/** Shows how far a long picture is, and then the editor. */
@Composable
fun ShotHost(shooter: PageShooter) {
    val progress = shooter.progress
    val shot = shooter.shot
    if (progress != null) Dialog(onDismissRequest = shooter::cancel, properties = DialogProperties(dismissOnClickOutside = false)) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(24.dp), Arrangement.spacedBy(16.dp)) {
                Text("Taking a picture of the whole page", style = MaterialTheme.typography.titleMedium)
                val shown by animateFloatAsState(progress, label = "picture")
                LinearProgressIndicator({ shown }, Modifier.fillMaxWidth())
                TextButton(onClick = shooter::cancel, modifier = Modifier.align(Alignment.End)) { Text("Cancel") }
            }
        }
    } else if (shot != null) Dialog(onDismissRequest = { shooter.shot = null }, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        ShotEditor(shot) { shooter.shot = null }
    }
}

@Composable
private fun ShotEditor(shot: Shot, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val whole = remember(shot) { CropBox(0f, 0f, shot.width.toFloat(), shot.height.toFloat()) }
    val steps = remember(shot) { mutableStateListOf(Work(emptyList(), whole)) }
    var tool by remember { mutableStateOf<ShotTool?>(null) }
    var pen by remember { mutableStateOf(PENS.first()) }
    var isBusy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var askLeave by remember { mutableStateOf(false) }
    val work = steps.last()
    val leave = { if (steps.size > 1) askLeave = true else close() }
    fun finish(use: suspend (Bitmap) -> Unit) {
        if (isBusy) return
        isBusy = true
        scope.launch {
            problem = try {
                use(withContext(Dispatchers.Default) { paint(shot, work) })
                null
            } catch (e: IOException) {
                e.message ?: "The picture could not be saved."
            } catch (_: OutOfMemoryError) {
                "The phone has too little free memory. Crop the picture first."
            }
            isBusy = false
        }
    }
    BackHandler { if (tool != null) tool = null else leave() }
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    val ground = MaterialTheme.colorScheme.surfaceContainerHighest
    SideEffect {
        if (window != null) WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = needsDarkSymbols(ground)
            isAppearanceLightNavigationBars = needsDarkSymbols(ground)
        }
    }
    Surface(Modifier.fillMaxSize(), color = ground) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(R.drawable.ic_close, "Close", onClick = leave)
                Spacer(Modifier.weight(1f))
                AppIconButton(R.drawable.ic_undo, "Undo", enabled = steps.size > 1) { steps.removeAt(steps.lastIndex) }
                AppIconButton(R.drawable.ic_share, "Share", enabled = !isBusy) { finish { context.startActivity(Graph.pictures.share(it, shot.name)) } }
                Button(
                    onClick = {
                        finish {
                            Graph.pictures.save(it, shot.name)
                            Graph.tabs.message = "Saved in your gallery, album Bull Browser"
                            close()
                        }
                    },
                    Modifier.padding(horizontal = 8.dp),
                    enabled = !isBusy,
                ) { Text("Save") }
            }
            if (isBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            problem?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error) }
            ShotCanvas(shot, work, tool, pen, Modifier.weight(1f).fillMaxWidth()) { steps += it }
            AnimatedVisibility(tool == ShotTool.DRAW) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.Center) {
                    val names = listOf("Red", "Yellow", "Blue", "Green", "Black", "White")
                    PENS.forEachIndexed { number, color ->
                        val isOn = color == pen
                        Box(Modifier.size(48.dp).clip(CircleShape).selectable(isOn, role = Role.RadioButton) { pen = color }.semantics { contentDescription = names[number] }, contentAlignment = Alignment.Center) {
                            val size by animateDpAsState(if (isOn) 34.dp else 24.dp, Motion.lively(), label = "pen")
                            Box(Modifier.size(size).background(color, CircleShape).border(2.dp, if (isOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape))
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                ShotTool.entries.forEach { one ->
                    FilterChip(tool == one, { tool = if (tool == one) null else one }, { Text(one.label) }, leadingIcon = { AppIcon(one.icon, null, size = 18.dp) })
                }
            }
        }
    }
    if (askLeave) AlertDialog(
        onDismissRequest = { askLeave = false },
        title = { Text("Leave without saving?") },
        text = { Text("The picture and what you drew on it would be lost.") },
        confirmButton = { TextButton(onClick = close) { Text("Leave") } },
        dismissButton = { TextButton(onClick = { askLeave = false }) { Text("Keep it open") } },
    )
}

/** One finger uses the tool, two fingers move the picture and make it bigger. Without a tool, one finger moves it too. */
@Composable
private fun ShotCanvas(shot: Shot, work: Work, tool: ShotTool?, pen: Color, modifier: Modifier, onWork: (Work) -> Unit) {
    val pictures = remember(shot) { shot.parts.map { it.asImageBitmap() } }
    var zoom by remember(shot) { mutableFloatStateOf(0f) }
    var place by remember(shot) { mutableStateOf(Offset.Zero) }
    // What the finger is just doing. It becomes a step when the finger goes up.
    var draft by remember { mutableStateOf<Mark?>(null) }
    var frame by remember { mutableStateOf<CropBox?>(null) }
    val now by rememberUpdatedState(work)
    val give by rememberUpdatedState(onWork)
    val accent = MaterialTheme.colorScheme.primary
    val density = LocalDensity.current.density
    val crop = frame ?: work.crop
    // Without the crop tool, only the part that stays is shown.
    val seen = if (tool == ShotTool.CROP) CropBox(0f, 0f, shot.width.toFloat(), shot.height.toFloat()) else work.crop
    BoxWithConstraints(modifier.clipToBounds()) {
        val wide = constraints.maxWidth.toFloat()
        val high = constraints.maxHeight.toFloat()
        val room = 20 * density
        val least = minOf((wide - 2 * room) / seen.width, (high - 2 * room) / seen.height)
        // A long page starts as wide as the screen, everything else fits as a whole.
        val fitted = if (seen.height / seen.width > 2 * high / wide) (wide - 2 * room) / seen.width else least
        fun settled(scale: Float, at: Offset): Offset {
            fun along(wanted: Float, start: Float, size: Float, space: Float): Float {
                val length = size * scale
                return if (length <= space - 2 * room) (space - length) / 2 - start * scale else wanted.coerceIn(space - room - (start + size) * scale, room - start * scale)
            }
            return Offset(along(at.x, seen.left, seen.width, wide), along(at.y, seen.top, seen.height, high))
        }
        LaunchedEffect(shot, seen, wide, high) {
            zoom = fitted
            place = settled(fitted, Offset(0f, Float.MAX_VALUE / 4))
        }
        Canvas(
            Modifier.fillMaxSize().semantics { contentDescription = "The picture" }.pointerInput(shot, tool, pen, seen, wide, high) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun inPicture(at: Offset) = (at - place) / zoom
                    fun inside(at: Offset) = Offset(at.x.coerceIn(seen.left, seen.right), at.y.coerceIn(seen.top, seen.bottom))
                    val start = inPicture(down.position)
                    val grip = if (tool == ShotTool.CROP) now.crop.gripAt(start.x, start.y, 28 * density / zoom) else null
                    var isMoving = tool == null || (tool == ShotTool.CROP && grip == null)
                    var points = listOf(inside(start))
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed }) break
                        if (event.changes.count { it.pressed } > 1) {
                            isMoving = true
                            draft = null
                            frame = null
                        }
                        if (isMoving) {
                            val center = event.calculateCentroid()
                            val next = (zoom * event.calculateZoom()).coerceIn(least, maxOf(fitted, least) * 8)
                            if (center != Offset.Unspecified) place = settled(next, center - (center - event.calculatePan() - place) / zoom * next)
                            zoom = next
                        } else {
                            val at = inPicture(event.changes.first().position)
                            when (tool) {
                                ShotTool.DRAW -> {
                                    points = points + inside(at)
                                    draft = Mark.Line(points, pen, 5 * density / zoom)
                                }
                                ShotTool.HIDE -> draft = Mark.Cover(points.first(), inside(at))
                                ShotTool.CROP -> if (grip != null) frame = now.crop.drag(grip, at.x - start.x, at.y - start.y, shot.width.toFloat(), shot.height.toFloat(), 48 * density / zoom)
                                null -> Unit
                            }
                        }
                        event.changes.forEach { it.consume() }
                    }
                    draft?.let { give(now.copy(marks = now.marks + it)) }
                    frame?.let { if (it != now.crop) give(now.copy(crop = it)) }
                    draft = null
                    frame = null
                }
            },
        ) {
            if (zoom == 0f) return@Canvas
            withTransform({
                translate(place.x, place.y)
                scale(zoom, zoom, Offset.Zero)
                clipRect(seen.left, seen.top, seen.right, seen.bottom)
            }) {
                var top = 0
                pictures.forEach { part ->
                    // Parts that are out of sight are not even handed to the graphics chip.
                    if (place.y + top * zoom < size.height && place.y + (top + part.height) * zoom > 0) drawImage(part, Offset(0f, top.toFloat()))
                    top += part.height
                }
                (work.marks + listOfNotNull(draft)).forEach { mark ->
                    when (mark) {
                        is Mark.Line -> drawPath(pathOf(mark.points), mark.color, style = Stroke(mark.width, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        is Mark.Cover -> rectOf(mark).let { drawRect(Color.Black, it.topLeft, it.size) }
                    }
                }
            }
            if (tool == ShotTool.CROP) {
                val box = Rect(crop.left * zoom + place.x, crop.top * zoom + place.y, crop.right * zoom + place.x, crop.bottom * zoom + place.y)
                val shade = Color.Black.copy(alpha = 0.55f)
                drawRect(shade, Offset.Zero, Size(size.width, box.top.coerceIn(0f, size.height)))
                box.bottom.coerceIn(0f, size.height).let { drawRect(shade, Offset(0f, it), Size(size.width, size.height - it)) }
                val from = box.top.coerceIn(0f, size.height)
                val tall = (box.bottom.coerceIn(0f, size.height) - from).coerceAtLeast(0f)
                drawRect(shade, Offset(0f, from), Size(box.left.coerceAtLeast(0f), tall))
                drawRect(shade, Offset(box.right, from), Size((size.width - box.right).coerceAtLeast(0f), tall))
                drawRect(accent, box.topLeft, box.size, style = Stroke(2 * density))
                listOf(box.topLeft, box.topRight, box.bottomLeft, box.bottomRight, box.topCenter, box.bottomCenter, box.centerLeft, box.centerRight).forEach {
                    drawCircle(Color.White, 8 * density, it)
                    drawCircle(accent, 6 * density, it)
                }
            }
        }
    }
}

private fun rectOf(mark: Mark.Cover) = Rect(minOf(mark.from.x, mark.to.x), minOf(mark.from.y, mark.to.y), maxOf(mark.from.x, mark.to.x), maxOf(mark.from.y, mark.to.y))

/** Rounds the corners between the points, so a quick line does not look broken. */
private fun pathOf(points: List<Offset>) = Path().apply {
    moveTo(points.first().x, points.first().y)
    for (i in 1 until points.size) {
        val last = points[i - 1]
        quadraticTo(last.x, last.y, (last.x + points[i].x) / 2, (last.y + points[i].y) / 2)
    }
    lineTo(points.last().x, points.last().y)
}

/** The finished picture in one piece. */
private fun paint(shot: Shot, work: Work): Bitmap {
    val crop = work.crop
    val picture = Bitmap.createBitmap(crop.width.roundToInt().coerceAtLeast(1), crop.height.roundToInt().coerceAtLeast(1), shot.parts.first().config ?: Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(picture)
    canvas.translate(-crop.left, -crop.top)
    var top = 0f
    shot.parts.forEach {
        canvas.drawBitmap(it, 0f, top, null)
        top += it.height
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    work.marks.forEach { mark ->
        when (mark) {
            is Mark.Line -> {
                paint.style = Paint.Style.STROKE
                paint.color = mark.color.toArgb()
                paint.strokeWidth = mark.width
                canvas.drawPath(pathOf(mark.points).asAndroidPath(), paint)
            }
            is Mark.Cover -> {
                paint.style = Paint.Style.FILL
                paint.color = android.graphics.Color.BLACK
                val box = rectOf(mark)
                canvas.drawRect(box.left, box.top, box.right, box.bottom, paint)
            }
        }
    }
    return picture
}
