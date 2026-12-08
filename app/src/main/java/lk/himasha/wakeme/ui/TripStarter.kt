package lk.himasha.wakeme.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import lk.himasha.wakeme.core.TripConfig
import lk.himasha.wakeme.tracking.TrackingService

fun Context.hasPreciseLocation() =
    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

private fun Context.hasNotifications() =
    Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

private fun Context.canFullScreen() =
    Build.VERSION.SDK_INT < 34 || getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

/**
 * Walks through the permissions a trip needs (precise location, notifications, full-screen alarm),
 * then starts tracking. Returns a function to call with the trip to start.
 */
@Composable
fun rememberTripStarter(onStarted: () -> Unit = {}): (TripConfig) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<TripConfig?>(null) }
    var dialog by remember { mutableStateOf<String?>(null) } // "location" | "fullscreen"
    var askedNotif by remember { mutableStateOf(false) }
    var askedFullScreen by remember { mutableStateOf(false) }

    lateinit var proceed: (TripConfig) -> Unit

    val locLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val cfg = pending ?: return@rememberLauncherForActivityResult
        if (context.hasPreciseLocation()) proceed(cfg) else dialog = "location"
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pending?.let { proceed(it) } // works without notifications too, just less visible
    }

    proceed = { cfg ->
        pending = cfg
        when {
            !context.hasPreciseLocation() -> locLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            )
            Build.VERSION.SDK_INT >= 33 && !context.hasNotifications() && !askedNotif -> {
                askedNotif = true
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            !context.canFullScreen() && !askedFullScreen -> {
                askedFullScreen = true
                dialog = "fullscreen"
            }
            else -> {
                pending = null
                TrackingService.start(context, cfg)
                onStarted()
            }
        }
    }

    when (dialog) {
        "location" -> AlertDialog(
            onDismissRequest = { dialog = null; pending = null },
            title = { Text("Precise location needed") },
            text = { Text("Wake Me uses GPS (no internet) to know where the train is. Allow precise location, then try again.") },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null; pending = null
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    )
                }) { Text("Open settings") }
            },
            dismissButton = { TextButton(onClick = { dialog = null; pending = null }) { Text("Cancel") } },
        )
        "fullscreen" -> AlertDialog(
            onDismissRequest = { dialog = null; pending?.let(proceed) },
            title = { Text("Show alarm on lock screen") },
            text = { Text("Allow Wake Me to show full-screen alarms so the wake-up screen appears over the lock screen. Sound and vibration work either way.") },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null
                    if (Build.VERSION.SDK_INT >= 34) {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.fromParts("package", context.packageName, null))
                            )
                        }
                    }
                    pending?.let(proceed)
                }) { Text("Allow") }
            },
            dismissButton = { TextButton(onClick = { dialog = null; pending?.let(proceed) }) { Text("Not now") } },
        )
    }

    return { cfg -> proceed(cfg) }
}
