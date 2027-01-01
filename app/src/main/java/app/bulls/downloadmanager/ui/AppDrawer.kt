package app.bulls.downloadmanager.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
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
import androidx.compose.material3.Badge
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bulls.downloadmanager.R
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

/** Everywhere the side menu can lead to. */
enum class MenuPlace(val label: String, @DrawableRes val icon: Int) {
    NEW_TAB("New tab", R.drawable.ic_add),
    INCOGNITO("New incognito tab", R.drawable.ic_incognito),
    BOOKMARKS("Bookmarks", R.drawable.ic_star),
    HISTORY("History", R.drawable.ic_history),
    WEB_APPS("Web apps", R.drawable.ic_web_app),
    DOWNLOADS("Downloads", R.drawable.ic_download),
    PASSWORDS("Passwords", R.drawable.ic_key),
    VAULT("Private Vault", R.drawable.ic_lock),
    APPEARANCE("Appearance", R.drawable.ic_palette),
    GESTURES("Gestures", R.drawable.ic_gesture),
    EXTENSIONS("Extensions", R.drawable.ic_extension),
    SETTINGS("Settings", R.drawable.ic_settings),
    UPDATE("Check for updates", R.drawable.ic_refresh),
    EXIT("Exit", R.drawable.ic_power),
}

private val groups = listOf(
    listOf(MenuPlace.NEW_TAB, MenuPlace.INCOGNITO),
    listOf(MenuPlace.BOOKMARKS, MenuPlace.HISTORY, MenuPlace.WEB_APPS, MenuPlace.DOWNLOADS, MenuPlace.PASSWORDS, MenuPlace.VAULT),
    listOf(MenuPlace.APPEARANCE, MenuPlace.GESTURES, MenuPlace.EXTENSIONS, MenuPlace.SETTINGS),
    listOf(MenuPlace.EXIT),
)

/** The menu that comes in from the left: the places of the browser, and nothing to adjust. BullsRoot opens and closes it. */
@Composable
fun AppDrawer(activeDownloads: Int, /** The number of a new version, or null when none is known. */ newVersion: String?, onOpen: (MenuPlace) -> Unit) {
    // Narrower than Material's own width, so there is always room beside it to tap it away.
    ModalDrawerSheet(Modifier.widthIn(max = 304.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Image(painterResource(R.drawable.logo), null, Modifier.size(44.dp))
            Text("Bull Browser", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            if (newVersion != null) DrawerItem(MenuPlace.UPDATE, "Update to $newVersion", isSelected = true) { onOpen(MenuPlace.UPDATE) }
            groups.forEachIndexed { index, places ->
                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                places.forEach { place ->
                    DrawerItem(place, badge = if (place == MenuPlace.DOWNLOADS && activeDownloads > 0) "$activeDownloads" else null) { onOpen(place) }
                }
            }
        }
    }
}

@Composable
private fun DrawerItem(place: MenuPlace, label: String = place.label, isSelected: Boolean = false, badge: String? = null, onClick: () -> Unit) = NavigationDrawerItem(
    label = { Text(label) },
    selected = isSelected,
    onClick = onClick,
    modifier = Modifier.padding(horizontal = 12.dp).height(50.dp),
    icon = { AppIcon(place.icon, null) },
    badge = badge?.let { { Badge(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) { Text(it) } } },
)
