/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.home

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableDoubleState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import mozilla.components.browser.state.selector.normalTabs
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.MediaSessionState
import mozilla.components.concept.engine.mediasession.MediaSession
import mozilla.components.feature.media.R as mediaR
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.browser.MediaClock
import org.mozilla.fenix.dejavu.discover.Tip
import org.mozilla.fenix.dejavu.discover.TipGesture
import org.mozilla.fenix.dejavu.discover.tipTarget
import org.mozilla.fenix.dejavu.ui.iconPainter

/**
 * The media of a tab, for the player on the home screen.
 *
 * @property tabId The tab playing it.
 * @property url Address of the tab's page.
 * @property pageTitle Title of the tab's page.
 * @property state The tab's media session.
 */
@Immutable
data class HomeMedia(val tabId: String, val url: String, val pageTitle: String, val state: MediaSessionState) {
    /** Stays the same while the page keeps its media session, see [MediaSessionState.timestamp]. */
    val key: String
        get() = "$tabId:${state.timestamp}"

    val isPlaying: Boolean
        get() = state.playbackState == MediaSession.PlaybackState.PLAYING
}

/**
 * The media the player on the home screen shows: of the tab that plays, or else of the one paused last, among the
 * normal tabs that are awake. Private tabs are left out, the way their media notification does not tell what they play,
 * and so are sleeping tabs, whose pages are gone.
 */
internal fun BrowserState.homeMedia(): HomeMedia? = normalTabs
    .filter { it.isAwake }
    .mapNotNull { tab ->
        tab.mediaSessionState
            ?.takeIf { it.playbackState in ShownPlaybackStates }
            ?.let { HomeMedia(tab.id, tab.content.url, tab.content.title, it) }
    }
    .maxByOrNull { it.state }

private val ShownPlaybackStates = setOf(MediaSession.PlaybackState.PLAYING, MediaSession.PlaybackState.PAUSED)

/**
 * The media the user closed the player of, by [HomeMedia.key]: it stays hidden until it plays again. Kept outside the
 * home screen, so the player does not come back each time the home screen shows.
 */
private var closedMediaKey by mutableStateOf<String?>(null)

/**
 * Whether the media of a tab was muted here, by tab id. Gecko does not tell when media is muted, so the player keeps
 * what it asked, outside the home screen too.
 */
private val mutedTabs = mutableStateMapOf<String, Boolean>()

/**
 * The player of the media [media] holds, at the bottom of the home screen like the media controls at the bottom of
 * Zen's sidebar (#119): the picture of the media, its title and artist, the tracks before and after when the page has
 * them, play and pause, how far it got with the time played and its length, where tapping or dragging seeks, and
 * mute. Tapping the title opens the tab with [onOpen]. Closing it pauses the media and hides the player until the
 * media plays again. While media plays, Firefox's media notification keeps Dejavu playing in the background, see
 * [org.mozilla.fenix.media.MediaSessionService]. [compact] leaves out the tracks before and after, for the narrow tab
 * sidebar.
 */
@Composable
internal fun MediaPlayerBar(
    media: State<HomeMedia?>,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    // Read here, so that the media moving on redraws only the player.
    val playing = media.value
    LaunchedEffect(playing?.key, playing?.isPlaying) {
        if (playing?.isPlaying == true && closedMediaKey == playing.key) closedMediaKey = null
    }
    val shown = playing?.takeIf { it.key != closedMediaKey }
    AnimatedVisibility(
        visible = shown != null,
        enter = expandVertically(expandFrom = Alignment.Bottom) + fadeIn(),
        exit = shrinkVertically(shrinkTowards = Alignment.Bottom) + fadeOut(),
        modifier = modifier,
    ) {
        // The player keeps showing the media it had while it goes away.
        var last by remember { mutableStateOf(shown) }
        if (shown != null) last = shown
        last?.let { current ->
            PlayerCard(
                media = current,
                compact = compact,
                onOpen = { onOpen(current.tabId) },
                onClose = {
                    if (current.isPlaying) current.state.controller.pause()
                    closedMediaKey = current.key
                },
            )
        }
    }
}

@Suppress("LongMethod")
@Composable
private fun PlayerCard(media: HomeMedia, compact: Boolean, onOpen: () -> Unit, onClose: () -> Unit) {
    val state = media.state
    val controller = state.controller
    val host = remember(media.url) { runCatching { java.net.URI(media.url).host }.getOrNull().orEmpty() }
    val title = state.metadata?.title?.takeIf { it.isNotBlank() } ?: media.pageTitle.ifBlank { host }
    val artist = state.metadata?.artist?.takeIf { it.isNotBlank() }?.let { if (host.isEmpty()) it else "$it · $host" }
        ?: host
    val duration = state.positionState.duration.takeIf { it > 0 && it.isFinite() }
        ?: state.elementMetadata?.duration?.takeIf { it > 0 && it.isFinite() }
    val position = rememberPosition(media.tabId, state, duration)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(PlayerShape)
            .background(LocalHomeShades.current.control)
            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .tipTarget(Tip.MEDIA_PLAYER, TipGesture.Tap, enabled = !compact)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpen),
            ) {
                Artwork(media)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee(),
                    )
                    Text(
                        text = artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalHomeShades.current.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!compact && state.features.contains(MediaSession.Feature.PREVIOUS_TRACK)) {
                PlayerButton(
                    icon = iconsR.drawable.mozac_ic_play_previous_fill_24,
                    description = stringResource(mediaR.string.mozac_feature_media_notification_action_previous),
                    onClick = { controller.previousTrack() },
                )
            }
            if (media.isPlaying) {
                PlayerButton(
                    icon = iconsR.drawable.mozac_ic_pause_fill_24,
                    description = stringResource(mediaR.string.mozac_feature_media_notification_action_pause),
                    onClick = { controller.pause() },
                )
            } else {
                PlayerButton(
                    icon = iconsR.drawable.mozac_ic_play_fill_24,
                    description = stringResource(mediaR.string.mozac_feature_media_notification_action_play),
                    onClick = { controller.play() },
                )
            }
            if (!compact && state.features.contains(MediaSession.Feature.NEXT_TRACK)) {
                PlayerButton(
                    icon = iconsR.drawable.mozac_ic_play_next_fill_24,
                    description = stringResource(mediaR.string.mozac_feature_media_notification_action_next),
                    onClick = { controller.nextTrack() },
                )
            }
            PlayerButton(
                icon = iconsR.drawable.mozac_ic_cross_24,
                description = stringResource(R.string.dejavu_media_close),
                onClick = onClose,
                small = true,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(32.dp)) {
            // Pages rarely say they can seek, but Gecko seeks their media itself, so media with a length always can,
            // as in Firefox's media notification.
            if (duration != null) {
                SeekBar(position = position, duration = duration) { seconds ->
                    controller.seekTo(seconds, fast = false)
                }
            } else {
                Spacer(Modifier.weight(1f))
            }
            val muted = mutedTabs[media.tabId] ?: state.muted
            PlayerButton(
                icon = if (muted) iconsR.drawable.mozac_ic_audio_muted_24 else iconsR.drawable.mozac_ic_audio_24,
                description = stringResource(if (muted) R.string.dejavu_media_unmute else R.string.dejavu_media_mute),
                onClick = {
                    controller.muteAudio(!muted)
                    mutedTabs[media.tabId] = !muted
                },
                small = true,
            )
        }
    }
}

/**
 * The time played, a bar of how far it got, and the length of the media. Tapping the bar or dragging it shows where it
 * would go, and lifting the finger asks the page to seek there with [onSeek], in seconds. The bar stays there until
 * the page tells it got there.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun androidx.compose.foundation.layout.RowScope.SeekBar(
    position: MutableDoubleState,
    duration: Double,
    onSeek: (Double) -> Unit,
) {
    var dragged by remember { mutableStateOf<Float?>(null) }
    var sought by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(sought) {
        val target = sought ?: return@LaunchedEffect
        withTimeoutOrNull(SEEK_WAIT_MS) {
            snapshotFlow { position.doubleValue }.first { abs(it - target * duration) < SEEK_REACHED_SECONDS }
        }
        sought = null
    }
    val shown = dragged ?: sought
    val fraction = shown ?: (position.doubleValue / duration).toFloat().coerceIn(0f, 1f)
    TimeText(shown?.let { it * duration } ?: position.doubleValue)
    Slider(
        value = fraction,
        onValueChange = { dragged = it },
        onValueChangeFinished = {
            dragged?.let { target ->
                sought = target
                onSeek(target * duration)
            }
            dragged = null
        },
        colors = SliderDefaults.colors(
            thumbColor = MaterialTheme.colorScheme.onSurface,
            activeTrackColor = MaterialTheme.colorScheme.onSurface,
            inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = TRACK_ALPHA),
        ),
        thumb = {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.onSurface),
            )
        },
        track = { sliderState ->
            SliderDefaults.Track(
                sliderState = sliderState,
                modifier = Modifier.height(3.dp),
                thumbTrackGapSize = 0.dp,
                drawStopIndicator = null,
                colors = SliderDefaults.colors(
                    activeTrackColor = MaterialTheme.colorScheme.onSurface,
                    inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = TRACK_ALPHA),
                ),
            )
        },
        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
    )
    TimeText(duration)
}

/** [seconds] as the clock shows them, like 3:05 or 1:02:09. */
internal fun formatMediaTime(seconds: Double): String {
    val total = seconds.coerceAtLeast(0.0).toLong()
    val hours = total / SECONDS_PER_HOUR
    val minutes = total % SECONDS_PER_HOUR / SECONDS_PER_MINUTE
    val rest = total % SECONDS_PER_MINUTE
    return if (hours > 0) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, rest)
    } else {
        String.format(Locale.ROOT, "%d:%02d", minutes, rest)
    }
}

@Composable
private fun TimeText(seconds: Double) {
    Text(
        text = formatMediaTime(seconds),
        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
        color = LocalHomeShades.current.label,
        modifier = Modifier.widthIn(min = 32.dp),
        maxLines = 1,
    )
}

/** The page's picture of the media, or else the site's icon. */
@Composable
private fun Artwork(media: HomeMedia) {
    val metadata = media.state.metadata
    val artwork by produceState<Bitmap?>(initialValue = null, metadata) {
        value = runCatching { metadata?.getArtwork?.invoke() }.getOrNull()
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(ArtworkSize)
            .clip(ArtworkShape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = ARTWORK_BACKGROUND_ALPHA)),
    ) {
        val picture = artwork
        if (picture != null) {
            val bitmap = remember(picture) { picture.asImageBitmap() }
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(ArtworkSize),
            )
        } else {
            SiteIcon(url = media.url, size = 22.dp)
        }
    }
}

/**
 * Where the media is, in seconds, see [MediaClock]: while it plays, it moves on by itself from where the page last said
 * it was, at the page's speed.
 */
@Composable
private fun rememberPosition(tabId: String, state: MediaSessionState, duration: Double?): MutableDoubleState {
    val position = remember { mutableDoubleStateOf(0.0) }
    val playing = state.playbackState == MediaSession.PlaybackState.PLAYING
    LaunchedEffect(tabId, state.positionState, duration, playing) {
        do {
            val now = MediaClock.positionOf(tabId) ?: state.positionState.position
            position.doubleValue = if (duration != null) shownPosition(now, duration) else now
            if (playing) withFrameMillis { }
        } while (playing)
    }
    return position
}

/**
 * Where media [duration] seconds long is shown to be when [position] says where it would be. Media still playing well
 * past its end started over, as looping media does without the page telling, so the time runs on from the start.
 */
internal fun shownPosition(position: Double, duration: Double): Double =
    if (position > duration + LOOP_SLACK_SECONDS) position % duration else position.coerceIn(0.0, duration)

// Media that ends stops playing within this, so only media that started over plays on past it.
private const val LOOP_SLACK_SECONDS = 0.5

@Composable
private fun PlayerButton(@DrawableRes icon: Int, description: String, onClick: () -> Unit, small: Boolean = false) {
    IconButton(onClick = onClick, modifier = Modifier.size(if (small) 36.dp else 40.dp)) {
        Icon(
            painter = iconPainter(icon),
            contentDescription = description,
            tint = if (small) LocalHomeShades.current.label else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(if (small) 18.dp else 22.dp),
        )
    }
}

private val PlayerShape = RoundedCornerShape(20.dp)
private val ArtworkSize = 40.dp
private val ArtworkShape = RoundedCornerShape(10.dp)
private const val TRACK_ALPHA = 0.25f
private const val SEEK_WAIT_MS = 2_000L
private const val SEEK_REACHED_SECONDS = 1.5
private const val ARTWORK_BACKGROUND_ALPHA = 0.08f
private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3600L
