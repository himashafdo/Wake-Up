package lk.himasha.wakeme

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import lk.himasha.wakeme.core.Format
import lk.himasha.wakeme.tracking.TrackingService
import lk.himasha.wakeme.tracking.TripState
import lk.himasha.wakeme.tracking.TripStatus
import lk.himasha.wakeme.ui.alarm.AlarmContent
import lk.himasha.wakeme.ui.theme.WakeMeTheme

/** Shown over the lock screen when the alarm fires. */
class AlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            // Show over the lock screen without asking to unlock: stopping the alarm shouldn't need a PIN.
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()

        setContent {
            WakeMeTheme {
                val status by TripState.status.collectAsState()
                val s = status
                // Alarm already stopped (or app restarted): nothing to show.
                LaunchedEffect(s) { if (s !is TripStatus.Active || !s.alarming) finish() }
                if (s is TripStatus.Active) {
                    AlarmContent(
                        destination = s.destinationName,
                        detail = s.progress?.let { "${Format.distance(it.remainingM)} to go" },
                        onDismiss = {
                            TrackingService.dismissAlarm(this@AlarmActivity)
                            finish()
                        },
                    )
                }
            }
        }
    }
}
