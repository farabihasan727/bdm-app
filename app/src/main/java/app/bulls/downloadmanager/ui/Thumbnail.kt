package app.bulls.downloadmanager.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.video.videoFrameMillis

/**
 * The small picture of a file in a list. [picture] is a web address, or a video on the phone, from which one frame is
 * taken. It is read in the background in exactly this size and kept in memory, so scrolling never waits for it. Until
 * then, and when there is none, the icon shows.
 */
@Composable
fun FileThumbnail(picture: Any?, @DrawableRes icon: Int, isPrivate: Boolean = false, size: Dp = 56.dp) {
    Box(Modifier.size(size).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        AppIcon(icon, null, size = size * 0.55f, tint = MaterialTheme.colorScheme.primary)
        if (picture != null) {
            val context = LocalContext.current
            val request = remember(picture, isPrivate) {
                ImageRequest.Builder(context)
                    .data(picture)
                    // The first moment of many videos is black.
                    .videoFrameMillis(1_000)
                    // Pictures of private downloads are not written to the phone.
                    .diskCachePolicy(if (isPrivate) CachePolicy.DISABLED else CachePolicy.ENABLED)
                    .build()
            }
            AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}
