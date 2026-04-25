package com.example.wakeup  // <-- REPLACE

import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.location.Location
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.google.android.gms.location.*
import android.media.Ringtone

class LocationService : Service() {

    private lateinit var fusedClient: FusedLocationProviderClient
    private lateinit var callback: LocationCallback
    private var targetLat = 0.0
    private var targetLng = 0.0
    private var targetName = ""
    private var triggerDistance = 2000f  // meters
    private var alarmed = false
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null

    companion object {
        const val CHANNEL_ID = "wake_me_channel"
        const val NOTIF_ID = 1
        const val EXTRA_LAT = "lat"
        const val EXTRA_LNG = "lng"
        const val EXTRA_NAME = "name"
        const val EXTRA_DISTANCE = "distance"
        const val ACTION_UPDATE = "com.wakeme.UPDATE"
        const val ACTION_ALARM = "com.wakeme.ALARM"
        const val ACTION_STOP_ALARM = "com.wakeme.STOP_ALARM"  // NEW
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
    }

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_ALARM) {
            stopAlarm()
            return START_STICKY
        }

        targetLat = intent?.getDoubleExtra(EXTRA_LAT, 0.0) ?: 0.0
        targetLng = intent?.getDoubleExtra(EXTRA_LNG, 0.0) ?: 0.0
        targetName = intent?.getStringExtra(EXTRA_NAME) ?: "Destination"
        triggerDistance = intent?.getFloatExtra(EXTRA_DISTANCE, 2000f) ?: 2000f
        alarmed = false

        startForeground(NOTIF_ID, buildNotification("Tracking… waiting for GPS"))

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 15000L)
            .setMinUpdateIntervalMillis(10000L)
            .build()

        callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                handleLocation(loc)
            }
        }

        fusedClient.requestLocationUpdates(request, callback, mainLooper)
        return START_STICKY
    }

    private fun handleLocation(loc: Location) {
        val target = Location("target").apply {
            latitude = targetLat
            longitude = targetLng
        }
        val distance = loc.distanceTo(target)

        // broadcast to UI (this is fine — UI updates, no notification)
        sendBroadcast(Intent(ACTION_UPDATE).apply {
            setPackage(packageName)
            putExtra("distance", distance)
            putExtra("lat", loc.latitude)
            putExtra("lng", loc.longitude)
        })

        // Only fire alarm ONCE when we reach trigger distance
        if (distance <= triggerDistance && !alarmed) {
            alarmed = true
            fireAlarm()
        }
    }

    private fun fireAlarm() {
        // sound — keep reference so we can stop it
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ringtone = RingtoneManager.getRingtone(this, uri)
            ringtone?.play()
        } catch (_: Exception) {}

        // vibrate — keep reference
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(VIBRATOR_SERVICE) as Vibrator
        }
        val pattern = longArrayOf(0, 600, 300, 600, 300, 600)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))  // 0 = loop
        } else {
            @Suppress("DEPRECATION")
            vibrator?.vibrate(pattern, 0)  // 0 = loop
        }

        // broadcast so UI can show "WAKE UP" screen
        sendBroadcast(Intent(ACTION_ALARM).setPackage(packageName))

        // heads-up notification
        val wakeNotif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("WAKE UP!")
            .setContentText("Approaching $targetName")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setFullScreenIntent(
                PendingIntent.getActivity(
                    this, 0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                ), true
            )
            .build()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(99, wakeNotif)
    }

    fun stopAlarm() {
        try { ringtone?.stop() } catch (_: Exception) {}
        try { vibrator?.cancel() } catch (_: Exception) {}
        ringtone = null
        vibrator = null
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(99)
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Wake Me — $targetName")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID, "Wake Me Tracker",
                NotificationManager.IMPORTANCE_LOW  // was IMPORTANCE_HIGH
            ).apply {
                setSound(null, null)
                enableVibration(false)
            }
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(ch)
        }
    }



    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopAlarm()
        try { fusedClient.removeLocationUpdates(callback) } catch (_: Exception) {}
        super.onDestroy()
    }
}