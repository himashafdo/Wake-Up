package lk.himasha.wakeme

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import lk.himasha.wakeme.core.Format
import lk.himasha.wakeme.core.RailNetwork
import lk.himasha.wakeme.data.RailRepository
import lk.himasha.wakeme.data.TripPrefs
import lk.himasha.wakeme.tracking.TrackingService
import lk.himasha.wakeme.tracking.TripState
import lk.himasha.wakeme.tracking.TripStatus
import lk.himasha.wakeme.ui.alarm.AlarmContent
import lk.himasha.wakeme.ui.home.HomeScreen
import lk.himasha.wakeme.ui.rememberTripStarter
import lk.himasha.wakeme.ui.theme.WakeMeTheme
import lk.himasha.wakeme.ui.trip.TripScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        TrackingService.createChannels(this)
        setContent {
            WakeMeTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    App()
                }
            }
        }
    }
}

@Composable
private fun App() {
    val context = LocalContext.current
    val prefs = remember { TripPrefs(context) }
    val network by produceState<RailNetwork?>(null) {
        value = withContext(Dispatchers.Default) { RailRepository.get(context) }
    }
    val status by TripState.status.collectAsState()
    // A trip saved as active while no service is running means the process was killed mid-trip.
    var interrupted by remember { mutableStateOf(if (status is TripStatus.Idle) prefs.activeTrip else null) }
    val startTrip = rememberTripStarter(onStarted = { interrupted = null })

    val net = network
    if (net == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }

    when (val s = status) {
        is TripStatus.Active ->
            if (s.alarming) {
                AlarmContent(
                    destination = s.destinationName,
                    detail = s.progress?.let { "${Format.distance(it.remainingM)} to go" },
                    onDismiss = { TrackingService.dismissAlarm(context) },
                )
            } else {
                TripScreen(s, onStop = { TrackingService.stop(context) })
            }
        TripStatus.Idle -> HomeScreen(
            network = net,
            prefs = prefs,
            interrupted = interrupted,
            onStart = startTrip,
            onDiscardInterrupted = {
                prefs.activeTrip = null
                interrupted = null
            },
        )
    }
}
