package app.bulls.downloadmanager.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.data.AppSettings
import app.bulls.downloadmanager.download.TypeFilter

val TypeFilter.icon: Int
    get() = when (this) {
        TypeFilter.EVERYTHING -> R.drawable.ic_apps
        TypeFilter.COMPRESSED -> R.drawable.ic_archive
        TypeFilter.DOCUMENTS -> R.drawable.ic_document
        TypeFilter.MUSIC -> R.drawable.ic_music
        TypeFilter.VIDEOS -> R.drawable.ic_movie
        TypeFilter.SUBTITLES -> R.drawable.ic_subtitles
        TypeFilter.PHOTOS -> R.drawable.ic_photo
    }

/** The menu that comes in from the left. BullsRoot opens and closes it. */
@Composable
fun AppDrawer(
    settings: AppSettings,
    filter: TypeFilter,
    onFilter: (TypeFilter) -> Unit,
    onShare: () -> Unit,
    onPasswords: () -> Unit,
    /** The number of a new version, or null when none is known. */
    newVersion: String?,
    onUpdate: () -> Unit,
    onAbout: () -> Unit,
    onExit: () -> Unit,
) {
    // Narrower than Material's own width, so there is always room beside it to tap it away.
    ModalDrawerSheet(Modifier.widthIn(max = 304.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Image(painterResource(R.drawable.logo), null, Modifier.size(44.dp))
            Column {
                Text("BDM", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                Text(
                    "BULL DOWNLOAD MANAGER",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        SectionLine()
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            DrawerSection("TYPES") {
                TypeFilter.entries.forEach { type -> DrawerItem(type.label, type.icon, isSelected = type == filter) { onFilter(type) } }
            }
            SectionLine()

            DrawerSection("DOWNLOAD") { DownloadOptions(settings) }
            SectionLine()
            DrawerSection("NOTIFICATIONS") { NotificationOptions(settings.notifications) }
            SectionLine()
            DrawerSection("APP") {
                DrawerItem("Share the app", R.drawable.ic_share, onClick = onShare)
                DrawerItem("Password manager", R.drawable.ic_key, onClick = onPasswords)
                DrawerItem(if (newVersion != null) "Update to $newVersion" else "Check for updates", R.drawable.ic_refresh, isSelected = newVersion != null, onClick = onUpdate)
                DrawerItem("About and licences", R.drawable.ic_info, onClick = onAbout)
            }
        }
        SectionLine()
        DrawerItem("Exit", R.drawable.ic_power, Modifier.padding(vertical = 8.dp), onClick = onExit)
    }
}

/** A heading that folds its items away and brings them back. */
@Composable
private fun DrawerSection(title: String, content: @Composable () -> Unit) {
    var isOpen by remember { mutableStateOf(true) }
    val turn by animateFloatAsState(if (isOpen) 180f else 0f, tween(Motion.SHORT), label = "section")
    Row(
        Modifier.fillMaxWidth().height(48.dp)
            .clickable(onClickLabel = if (isOpen) "Fold" else "Unfold", role = Role.Button) { isOpen = !isOpen }
            .padding(start = 28.dp, end = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AppIcon(R.drawable.ic_expand, null, Modifier.graphicsLayer { rotationZ = turn }, 20.dp, MaterialTheme.colorScheme.onSurfaceVariant)
    }
    AnimatedVisibility(
        isOpen,
        enter = expandVertically(tween(Motion.MEDIUM, easing = Motion.arrive)) + fadeIn(tween(Motion.MEDIUM)),
        exit = shrinkVertically(tween(Motion.SHORT)) + fadeOut(tween(Motion.LEAVE)),
    ) { Column(Modifier.padding(bottom = 8.dp)) { content() } }
}

@Composable
private fun DrawerItem(label: String, @DrawableRes icon: Int, modifier: Modifier = Modifier, isSelected: Boolean = false, onClick: () -> Unit) {
    NavigationDrawerItem(
        label = { Text(label) },
        selected = isSelected,
        onClick = onClick,
        modifier = modifier.padding(horizontal = 12.dp).height(48.dp),
        icon = { AppIcon(icon, null) },
    )
}

@Composable
private fun SectionLine() = HorizontalDivider(Modifier.padding(horizontal = 28.dp), color = MaterialTheme.colorScheme.outlineVariant)
