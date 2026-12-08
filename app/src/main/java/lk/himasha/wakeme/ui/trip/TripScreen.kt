package lk.himasha.wakeme.ui.trip

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import lk.himasha.wakeme.core.Format
import lk.himasha.wakeme.tracking.TripStatus

@Composable
fun TripScreen(status: TripStatus.Active, onStop: () -> Unit) {
    val p = status.progress
    val c = MaterialTheme.colorScheme

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Text("To", style = MaterialTheme.typography.titleMedium, color = c.onSurfaceVariant)
        Text(
            status.destinationName,
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            listOfNotNull(p?.routeName, "Wake ${Format.trigger(status.config)}").joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = c.onSurfaceVariant,
        )

        Spacer(Modifier.weight(1f))

        // The one number that matters, big enough to read half asleep.
        Text(
            when {
                p == null -> "Finding GPS…"
                p.etaSec == null -> Format.distance(p.remainingM)
                else -> Format.eta(p.etaSec)
            },
            style = MaterialTheme.typography.displayLarge,
            fontWeight = FontWeight.Black,
            color = if (p == null) c.onSurfaceVariant else c.onSurface,
        )
        if (p != null) {
            Text(
                buildString {
                    append(Format.stations(p.stationsLeft))
                    if (p.etaSec != null) append(" · ").append(Format.distance(p.remainingM))
                    else append(" · ETA once moving")
                },
                style = MaterialTheme.typography.titleLarge,
                color = c.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(28.dp))
        TrainTrack(
            fraction = p?.fraction ?: 0f,
            ticks = p?.ticks.orEmpty(),
            moving = (p?.speedMps ?: 0.0) > 2.0 && !status.waitingForGps,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(p?.startName ?: "Start", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
            Text(status.destinationName, style = MaterialTheme.typography.labelLarge, color = c.tertiary)
        }

        Spacer(Modifier.height(20.dp))
        if (p?.nextStopName != null) {
            Card(colors = CardDefaults.cardColors(containerColor = c.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Next", style = MaterialTheme.typography.labelLarge, color = c.onSecondaryContainer)
                    Spacer(Modifier.padding(6.dp))
                    Text(
                        p.nextStopName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = c.onSecondaryContainer,
                    )
                }
            }
        }

        val warning = when {
            status.waitingForGps && p != null -> "GPS signal lost — still tracking, will update when it's back."
            p != null && p.offTrackM > 1_500 -> "You seem to be ${Format.distance(p.offTrackM)} from the line. Are you on the train?"
            p == null -> "Keep the phone where it can see the sky for the first fix. Works offline."
            else -> null
        }
        if (warning != null) {
            Spacer(Modifier.height(12.dp))
            Text(warning, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        }

        Spacer(Modifier.weight(1f))
        OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Text("Stop tracking", style = MaterialTheme.typography.titleMedium)
        }
    }
}
