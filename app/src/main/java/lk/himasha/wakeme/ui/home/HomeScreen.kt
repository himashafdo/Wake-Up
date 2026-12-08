package lk.himasha.wakeme.ui.home

import android.Manifest
import android.annotation.SuppressLint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import lk.himasha.wakeme.core.Format
import lk.himasha.wakeme.core.RailNetwork
import lk.himasha.wakeme.core.TripConfig
import lk.himasha.wakeme.core.TriggerMode
import lk.himasha.wakeme.data.TripPrefs
import lk.himasha.wakeme.ui.hasPreciseLocation
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    network: RailNetwork,
    prefs: TripPrefs,
    interrupted: TripConfig?,
    onStart: (TripConfig) -> Unit,
    onDiscardInterrupted: () -> Unit,
) {
    val context = LocalContext.current
    var fromId by rememberSaveable { mutableStateOf<String?>(null) }
    var fromIsAuto by rememberSaveable { mutableStateOf(true) }
    var toId by rememberSaveable { mutableStateOf<String?>(null) }
    var mode by rememberSaveable { mutableStateOf(prefs.lastMode) }
    var value by rememberSaveable { mutableIntStateOf(prefs.lastValue(prefs.lastMode)) }
    var picking by rememberSaveable { mutableStateOf<String?>(null) } // "from" | "to"
    var saved by remember { mutableStateOf(prefs.savedTrips) }
    var locating by remember { mutableStateOf(false) }

    // Auto-fill From with the nearest station (GPS only, works offline).
    @SuppressLint("MissingPermission")
    fun detectNearest() {
        if (!context.hasPreciseLocation()) return
        locating = true
        LocationServices.getFusedLocationProviderClient(context)
            .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
            .addOnSuccessListener { loc ->
                locating = false
                if (loc != null && fromIsAuto) fromId = network.nearestStation(loc.latitude, loc.longitude)?.id
            }
            .addOnFailureListener { locating = false }
    }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        detectNearest()
    }
    LaunchedEffect(Unit) {
        if (fromIsAuto && fromId == null) {
            if (context.hasPreciseLocation()) detectNearest()
            else askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    fun config() = toId?.let { TripConfig(it, fromId?.takeIf { f -> f != it }, mode, value) }

    fun start(c: TripConfig) {
        prefs.lastMode = c.mode
        prefs.setLastValue(c.mode, c.value)
        onStart(c)
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Text("Wake Me", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        Text(
            "Never miss your stop again.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))

        if (interrupted != null) {
            val name = network.station(interrupted.toId)?.name ?: "your stop"
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                Column(Modifier.padding(16.dp)) {
                    Text("Trip to $name was interrupted", style = MaterialTheme.typography.titleMedium)
                    Row {
                        TextButton(onClick = { onStart(interrupted) }) { Text("Resume") }
                        TextButton(onClick = onDiscardInterrupted) { Text("Discard") }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        if (saved.isNotEmpty()) {
            Text("Saved trips", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                saved.forEach { t ->
                    val from = t.fromId?.let { network.station(it)?.name }
                    val to = network.station(t.toId)?.name ?: return@forEach
                    Card(
                        onClick = { start(t) },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        modifier = Modifier.width(180.dp),
                    ) {
                        Column(Modifier.padding(start = 14.dp, top = 12.dp, end = 4.dp, bottom = 4.dp)) {
                            Text(
                                if (from != null) "$from →" else "→",
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(to, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(Format.trigger(t), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                                TextButton(onClick = {
                                    saved = saved - t
                                    prefs.savedTrips = saved
                                }) { Text("✕") }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }

        Card(Modifier.fillMaxWidth()) {
            StationRow(
                label = "From",
                value = fromId?.let { network.station(it)?.name }
                    ?: if (locating) "Finding nearest station…" else "Detect automatically",
                hint = if (fromIsAuto && fromId != null) "Nearest station" else null,
                onClick = { picking = "from" },
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            StationRow(
                label = "To",
                value = toId?.let { network.station(it)?.name } ?: "Choose your stop",
                hint = toId?.let { network.linesOf(it).joinToString(" · ") },
                onClick = { picking = "to" },
                emphasize = toId == null,
            )
        }

        Spacer(Modifier.height(24.dp))
        Text("Wake me", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            TriggerMode.entries.forEachIndexed { i, m ->
                SegmentedButton(
                    selected = mode == m,
                    onClick = {
                        if (mode != m) {
                            mode = m
                            value = prefs.lastValue(m)
                        }
                    },
                    shape = SegmentedButtonDefaults.itemShape(i, TriggerMode.entries.size),
                ) { Text(if (m == TriggerMode.MINUTES) "Minutes before" else "Stations before") }
            }
        }
        Spacer(Modifier.height(16.dp))
        val range = if (mode == TriggerMode.MINUTES) 1..30 else 1..5
        Text(
            Format.trigger(TripConfig("", null, mode, value)),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Slider(
            value = value.toFloat(),
            onValueChange = { value = it.roundToInt().coerceIn(range) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = range.last - range.first - 1,
        )
        Text(
            if (mode == TriggerMode.MINUTES) "Uses the train's live speed. Also rings if you get within 600 m."
            else "Rings as you leave the station that many stops before yours.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(28.dp))
        val cfg = config()
        Button(
            onClick = { cfg?.let(::start) },
            enabled = cfg != null,
            modifier = Modifier.fillMaxWidth().height(60.dp),
        ) { Text("Start", style = MaterialTheme.typography.titleLarge) }
        if (cfg != null && saved.none { it == cfg }) {
            TextButton(
                onClick = {
                    saved = saved + cfg
                    prefs.savedTrips = saved
                },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) { Text("Save this trip") }
        }
        Spacer(Modifier.height(32.dp))
        Text(
            "${network.stations.size} stations · ${network.routes.size} lines · Station data © OpenStreetMap contributors",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "Made by WHDF",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        )
    }

    when (picking) {
        "from" -> StationPicker(
            title = "From",
            network = network,
            autoOption = "Detect automatically",
            onPick = { s ->
                picking = null
                if (s == null) {
                    fromIsAuto = true
                    fromId = null
                    if (context.hasPreciseLocation()) detectNearest()
                    else askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                } else {
                    fromIsAuto = false
                    fromId = s.id
                }
            },
            onDismiss = { picking = null },
        )
        "to" -> StationPicker(
            title = "To",
            network = network,
            autoOption = null,
            onPick = { s -> picking = null; toId = s?.id },
            onDismiss = { picking = null },
        )
    }
}

@Composable
private fun StationRow(label: String, value: String, hint: String?, onClick: () -> Unit, emphasize: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(56.dp))
        Column(Modifier.weight(1f)) {
            Text(
                value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (emphasize) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (hint != null) {
                Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
