package lk.himasha.wakeme.tracking

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import lk.himasha.wakeme.AlarmActivity
import lk.himasha.wakeme.MainActivity
import lk.himasha.wakeme.R
import lk.himasha.wakeme.core.Fix
import lk.himasha.wakeme.core.Format
import lk.himasha.wakeme.core.TripConfig
import lk.himasha.wakeme.core.TripEngine
import lk.himasha.wakeme.data.RailRepository
import lk.himasha.wakeme.data.TripPrefs

/**
 * Foreground service that follows the trip with GPS (works offline) and rings when it's time.
 * The trip is persisted in [TripPrefs], so if Android kills and restarts the service it picks up where it was.
 */
class TrackingService : Service() {

    private lateinit var fused: FusedLocationProviderClient
    private lateinit var prefs: TripPrefs
    private lateinit var alarm: AlarmPlayer
    private val handler = Handler(Looper.getMainLooper())

    private var engine: TripEngine? = null
    private var destName = ""
    private var intervalMs = 0L
    private var lastFixAt = 0L
    private var alarming = false
    private var lastNotifText: String? = null

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.locations.forEach { onLocation(it) }
        }
    }

    /** Marks GPS as lost if no fix arrives for a while (tunnels, cuttings). */
    private val watchdog = object : Runnable {
        override fun run() {
            val e = engine ?: return
            val stale = System.currentTimeMillis() - lastFixAt > maxOf(45_000L, intervalMs * 3)
            publish(e, waiting = stale || e.lastProgress == null)
            handler.postDelayed(this, 15_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        fused = LocationServices.getFusedLocationProviderClient(this)
        prefs = TripPrefs(this)
        alarm = AlarmPlayer(this)
        createChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP, ACTION_DISMISS -> {
                stopTrip()
                return START_NOT_STICKY
            }
        }
        // ACTION_START, or a null intent when the system restarts us after killing the process.
        val config = prefs.activeTrip
        if (config == null) {
            stopTrip()
            return START_NOT_STICKY
        }
        if (!goForeground(config)) return START_NOT_STICKY
        if (engine?.config != config) beginTrip(config)
        return START_STICKY
    }

    private fun goForeground(config: TripConfig): Boolean {
        val name = RailRepository.get(this).station(config.toId)?.name ?: "your stop"
        return try {
            ServiceCompat.startForeground(
                this, NOTIF_TRIP, tripNotification("Waiting for GPS…", name, null),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0,
            )
            true
        } catch (e: Exception) {
            // Not allowed from the background (e.g. restarted after being killed) or permission revoked.
            showResumeNotification(name)
            TripState.set(TripStatus.Idle)
            stopSelf()
            false
        }
    }

    private fun beginTrip(config: TripConfig) {
        val network = RailRepository.get(this)
        val e = TripEngine(network, config)
        if (!e.isValid) {
            stopTrip()
            return
        }
        engine = e
        destName = network.station(config.toId)?.name ?: ""
        alarming = false
        lastFixAt = System.currentTimeMillis()
        publish(e, waiting = true)
        requestUpdates(5_000)
        handler.removeCallbacks(watchdog)
        handler.postDelayed(watchdog, 15_000)
    }

    @SuppressLint("MissingPermission") // checked before the service is started
    private fun requestUpdates(ms: Long) {
        if (ms == intervalMs) return
        intervalMs = ms
        fused.removeLocationUpdates(callback)
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, ms)
            .setMinUpdateIntervalMillis(ms / 2)
            .setWaitForAccurateLocation(false)
            .build()
        runCatching { fused.requestLocationUpdates(req, callback, Looper.getMainLooper()) }
    }

    private fun onLocation(loc: android.location.Location) {
        val e = engine ?: return
        if (alarming) return
        val p = e.onFix(Fix(loc.latitude, loc.longitude, if (loc.hasAccuracy()) loc.accuracy else 999f, loc.time))
        if (p != null) lastFixAt = System.currentTimeMillis()
        if (p?.shouldAlarm == true) {
            startAlarm(e)
            return
        }
        publish(e, waiting = e.lastProgress == null)
        requestUpdates(e.suggestedIntervalMs())
    }

    private fun publish(e: TripEngine, waiting: Boolean) {
        val p = e.lastProgress
        TripState.set(TripStatus.Active(e.config, destName, p, waiting, alarming))
        if (alarming) return
        val text = when {
            p == null -> "Waiting for GPS…"
            else -> buildString {
                append(Format.eta(p.etaSec)).append(" · ")
                append(Format.stations(p.stationsLeft)).append(" · ")
                append(Format.distance(p.remainingM))
                if (waiting) append(" · GPS lost")
            }
        }
        if (text != lastNotifText) {
            lastNotifText = text
            nm().notify(NOTIF_TRIP, tripNotification(text, destName, p?.fraction))
        }
    }

    private fun startAlarm(e: TripEngine) {
        alarming = true
        fused.removeLocationUpdates(callback)
        handler.removeCallbacks(watchdog)
        alarm.start()
        TripState.set(TripStatus.Active(e.config, destName, e.lastProgress, false, true))

        val full = PendingIntent.getActivity(
            this, 1, Intent(this, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(this, CH_ALARM)
            .setSmallIcon(R.drawable.ic_stat_train)
            .setContentTitle("Wake up!")
            .setContentText("Approaching $destName")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setFullScreenIntent(full, true)
            .setContentIntent(full)
            .build()
        // Replace the tracking notification so the alarm is the foreground notification.
        nm().cancel(NOTIF_TRIP)
        runCatching {
            ServiceCompat.startForeground(
                this, NOTIF_ALARM, n,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0,
            )
        }.onFailure { nm().notify(NOTIF_ALARM, n) }
    }

    private fun stopTrip() {
        alarm.stop()
        alarming = false
        engine = null
        intervalMs = 0
        handler.removeCallbacks(watchdog)
        runCatching { fused.removeLocationUpdates(callback) }
        prefs.activeTrip = null
        TripState.set(TripStatus.Idle)
        nm().cancel(NOTIF_ALARM)
        nm().cancel(NOTIF_TRIP)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun tripNotification(text: String, dest: String, fraction: Float?): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 2, Intent(this, TrackingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CH_TRIP)
            .setSmallIcon(R.drawable.ic_stat_train)
            .setContentTitle("To $dest")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .apply { if (fraction != null) setProgress(1000, (fraction * 1000).toInt(), false) }
            .build()
    }

    private fun showResumeNotification(dest: String) {
        val open = PendingIntent.getActivity(
            this, 3, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        nm().notify(
            NOTIF_RESUME,
            NotificationCompat.Builder(this, CH_ALARM)
                .setSmallIcon(R.drawable.ic_stat_train)
                .setContentTitle("Wake Me stopped tracking")
                .setContentText("Tap to resume your trip to $dest")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(open)
                .build(),
        )
    }

    private fun nm() = getSystemService(NotificationManager::class.java)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        alarm.stop()
        handler.removeCallbacks(watchdog)
        runCatching { fused.removeLocationUpdates(callback) }
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "lk.himasha.wakeme.START"
        const val ACTION_STOP = "lk.himasha.wakeme.STOP"
        const val ACTION_DISMISS = "lk.himasha.wakeme.DISMISS"
        private const val CH_TRIP = "trip"
        private const val CH_ALARM = "alarm"
        private const val NOTIF_TRIP = 1
        private const val NOTIF_ALARM = 2
        private const val NOTIF_RESUME = 3

        fun start(context: Context, config: TripConfig) {
            TripPrefs(context).activeTrip = config
            context.getSystemService(NotificationManager::class.java).cancel(NOTIF_RESUME)
            ContextCompat.startForegroundService(
                context, Intent(context, TrackingService::class.java).setAction(ACTION_START),
            )
        }

        fun stop(context: Context) {
            context.startService(Intent(context, TrackingService::class.java).setAction(ACTION_STOP))
        }

        fun dismissAlarm(context: Context) {
            context.startService(Intent(context, TrackingService::class.java).setAction(ACTION_DISMISS))
        }

        fun createChannels(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CH_TRIP, "Trip tracking", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shows progress to your stop"
                    setShowBadge(false)
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(CH_ALARM, "Wake-up alarm", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Wakes you before your stop"
                    setSound(null, null) // the service plays the alarm sound itself
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
        }
    }
}
