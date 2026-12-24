package dev.digitalducktape.openride.ui.classes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import coil.compose.AsyncImage
import coil.compose.rememberAsyncImagePainter
import dev.digitalducktape.openride.core.content.Video
import dev.digitalducktape.openride.core.content.youTubeThumbnailUrl
import dev.digitalducktape.openride.core.ride.RideEntryResult
import dev.digitalducktape.openride.ui.common.TimeFormat
import dev.digitalducktape.openride.ui.designsystem.BikePreview
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrEyebrow
import dev.digitalducktape.openride.ui.designsystem.component.OrPrimaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrScreenHeader
import dev.digitalducktape.openride.ui.theme.OpenRideTheme

/** A class the rider picked, and how the list they picked it from starts it. */
class ClassChoice(val video: Video, val start: () -> RideEntryResult)

/** "Hill Club · 30:12", with whatever is known. */
internal fun classByline(video: Video): String =
    listOfNotNull(video.channelName.ifEmpty { null }, video.durationSec?.let(TimeFormat::elapsed)).joinToString(" · ")

/**
 * A class before it starts (stateless): what it is and how the rider did on it before. Nothing
 * records until **Start class**, so looking at a class no longer leaves a ride behind.
 *
 * @param takes the rider's rides on it, or `null` while they load.
 */
@Composable
fun ClassPage(video: Video, takes: ClassTakes?, onStart: () -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(OrColors.Background)
            .padding(start = OrSpacing.ScreenGutter, end = OrSpacing.ScreenGutter, bottom = OrSpacing.lg),
    ) {
        OrScreenHeader(title = "Class", onBack = onBack)
        Row(
            modifier = Modifier.fillMaxWidth().weight(1f).padding(top = OrSpacing.md),
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.xl),
        ) {
            AsyncImage(
                // The lists' pictures are card-sized. Not every video has this one.
                model = youTubeThumbnailUrl(video.id, "hq720"),
                error = rememberAsyncImagePainter(video.thumbnailUrl, contentScale = ContentScale.Crop),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .weight(5f)
                    .aspectRatio(16f / 9f)
                    .clip(OrShapes.Medium)
                    .background(OrColors.SurfaceRaised),
            )
            Column(modifier = Modifier.weight(4f).fillMaxHeight()) {
                Text(
                    text = video.title,
                    style = OrType.ScreenTitle,
                    color = OrColors.OnBackground,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = classByline(video),
                    style = OrType.Body,
                    color = OrColors.OnSurfaceMuted,
                    modifier = Modifier.padding(top = OrSpacing.sm),
                )
                if (takes != null) PastTakes(takes, modifier = Modifier.padding(top = OrSpacing.xl))
                Spacer(Modifier.weight(1f))
                OrPrimaryButton(text = "Start class", onClick = onStart, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun PastTakes(takes: ClassTakes, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        if (takes.recent.isEmpty()) {
            Text("You haven't taken this class yet", style = OrType.Body, color = OrColors.OnSurfaceMuted)
            return@Column
        }
        OrEyebrow("Your rides on this class")
        takes.recent.forEachIndexed { index, take ->
            if (index > 0) HorizontalDivider(color = OrColors.Divider)
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = OrSpacing.sm),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(take.date, style = OrType.Subtitle, color = OrColors.OnBackground)
                Text(
                    text = if (take.isBest) "${take.result}, your best" else take.result,
                    style = OrType.Subtitle,
                    color = if (take.isBest) OrColors.Accent else OrColors.OnBackground,
                )
            }
        }
        if (takes.best != null) {
            Text(
                text = "You'll see how far ahead or behind your best you are as you ride.",
                style = OrType.Caption,
                color = OrColors.OnSurfaceMuted,
                modifier = Modifier.padding(top = OrSpacing.sm),
            )
        }
    }
}

@BikePreview
@Composable
private fun ClassPagePreview() {
    val best = ClassTake("Dec 9", "268 kJ", isBest = true)
    OpenRideTheme {
        ClassPage(previewVideos.first(), ClassTakes(listOf(best, ClassTake("Nov 22", "254 kJ")), best), onStart = {}, onBack = {})
    }
}
