package com.example.wakeup


import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout


class MainActivity : AppCompatActivity() {

    private lateinit var dropdown: AutoCompleteTextView
    private lateinit var distanceSeek: SeekBar
    private lateinit var distanceLabel: TextView
    private lateinit var statusLabel: TextView
    private lateinit var distanceValue: TextView
    private lateinit var distanceUnit: TextView
    private lateinit var startButton: MaterialButton

    private var selected: Station? = null
    private var triggerMeters = 2000f
    private var tracking = false
    private var alarmActive = false

    private lateinit var trainImage: ImageView
    private lateinit var sleepers: LinearLayout
    private var trainAnimator: ObjectAnimator? = null
    private var sleepersAnimator: ValueAnimator? = null

    private val updateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                LocationService.ACTION_UPDATE -> {
                    val d = intent.getFloatExtra("distance", -1f)
                    if (d >= 0) {
                        if (d >= 1000) {
                            distanceValue.text = "%.1f".format(d / 1000)
                            distanceUnit.text = "km away"
                        } else {
                            distanceValue.text = "%.0f".format(d)
                            distanceUnit.text = "meters away"
                        }
                        statusLabel.text = "TRACKING"
                    }
                }
                LocationService.ACTION_ALARM -> {
                    statusLabel.text = "WAKE UP!"
                    distanceValue.text = "🚨"
                    distanceUnit.text = "approaching ${selected?.name}"
                    // Transform the main button into a STOP ALARM button
                    startButton.text = "Stop Alarm"
                    startButton.setBackgroundColor(0xFFEF4444.toInt())
                    alarmActive = true
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        trainImage = findViewById(R.id.trainImage)
        sleepers = findViewById(R.id.sleepers)
        setupTrainAnimation(slow = true)

        dropdown = findViewById(R.id.stationDropdown)
        distanceSeek = findViewById(R.id.distanceSeek)
        distanceLabel = findViewById(R.id.distanceLabel)
        statusLabel = findViewById(R.id.statusLabel)
        distanceValue = findViewById(R.id.distanceValue)
        distanceUnit = findViewById(R.id.distanceUnit)
        startButton = findViewById(R.id.startButton)

        val sortedStations = Stations.all.sortedBy { it.name }
        val names = sortedStations.map { it.name }
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, names)
        dropdown.setAdapter(adapter)
        dropdown.threshold = 1

        dropdown.setOnItemClickListener { _, _, pos, _ ->
            // find the station by the name that was clicked (list is filtered, so index changes)
            val clickedName = adapter.getItem(pos) ?: return@setOnItemClickListener
            selected = sortedStations.find { it.name == clickedName }
            dropdown.setText(clickedName, false)  // display selected name, don't re-filter
        }

// Show full dropdown when user taps the field
        dropdown.setOnClickListener { dropdown.showDropDown() }
        dropdown.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) dropdown.showDropDown()
        }


        distanceSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val km = (progress.coerceAtLeast(1)) / 10f  // 0.1 to 5.0 km
                triggerMeters = km * 1000
                distanceLabel.text = "%.1f km before stop".format(km)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        startButton.setOnClickListener {
            when {
                alarmActive -> stopAlarmAndTracking()
                tracking -> stopTracking()
                else -> startFlow()
            }
        }
    }

    private fun stopAlarmAndTracking() {
        // Tell service to stop alarm
        val intent = Intent(this, LocationService::class.java).apply {
            action = LocationService.ACTION_STOP_ALARM
        }
        ContextCompat.startForegroundService(this, intent)

        alarmActive = false
        // Then fully stop tracking too
        stopTracking()
    }

    @Suppress("UnspecifiedRegisterReceiverFlag")
    override fun onResume() {
        super.onResume()
        val filter = IntentFilter().apply {
            addAction(LocationService.ACTION_UPDATE)
            addAction(LocationService.ACTION_ALARM)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(updateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(updateReceiver, filter)
        }
    }

    override fun onPause() {
        super.onPause()
        try { unregisterReceiver(updateReceiver) } catch (_: Exception) {}
    }

    private fun startFlow() {
        val s = selected
        if (s == null) {
            Toast.makeText(this, "Pick a station first", Toast.LENGTH_SHORT).show()
            return
        }
        if (!hasFineLocation()) {
            ActivityCompat.requestPermissions(this,
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 100)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotif()) {
            ActivityCompat.requestPermissions(this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !hasBackgroundLocation()) {
            AlertDialog.Builder(this)
                .setTitle("Background Location")
                .setMessage("For the alarm to work with phone in pocket, select \"Allow all the time\" on the next screen.")
                .setPositiveButton("OK") { _, _ ->
                    ActivityCompat.requestPermissions(this,
                        arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 102)
                }
                .show()
            return
        }
        startTracking(s)
    }

    private fun startTracking(s: Station) {
        val intent = Intent(this, LocationService::class.java).apply {
            putExtra(LocationService.EXTRA_LAT, s.lat)
            putExtra(LocationService.EXTRA_LNG, s.lng)
            putExtra(LocationService.EXTRA_NAME, s.name)
            putExtra(LocationService.EXTRA_DISTANCE, triggerMeters)

            setupTrainAnimation(slow = false)  // train speeds up
        }
        ContextCompat.startForegroundService(this, intent)
        tracking = true
        startButton.text = "Stop Tracking"
        startButton.setBackgroundColor(0xFFEF4444.toInt())
        statusLabel.text = "TRACKING"
        distanceUnit.text = "waiting for GPS fix…"
    }

    private fun stopTracking() {
        stopService(Intent(this, LocationService::class.java))
        tracking = false
        startButton.text = "Start Tracking"
        startButton.setBackgroundColor(0xFF3B82F6.toInt())
        statusLabel.text = "READY"
        distanceValue.text = "—"
        distanceUnit.text = "waiting for GPS"

        setupTrainAnimation(slow = true)  // train slows down
    }

    private fun hasFineLocation() = ContextCompat.checkSelfPermission(
        this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun hasBackgroundLocation() = ContextCompat.checkSelfPermission(
        this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun hasNotif(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startFlow()
        } else {
            Toast.makeText(this, "Permission needed for app to work", Toast.LENGTH_LONG).show()
        }
    }

    private fun setupTrainAnimation(slow: Boolean) {
        trainAnimator?.cancel()
        sleepersAnimator?.cancel()

        // Wait for view to be laid out so we know the screen width
        trainImage.post {
            val screenWidth = (trainImage.parent as View).width.toFloat()
            val trainWidth = trainImage.width.toFloat()

            val duration = if (slow) 12000L else 6000L  // slower when idle, faster when tracking

            // Animate train from right-off-screen to left-off-screen, loop
            trainAnimator = ObjectAnimator.ofFloat(
                trainImage, "translationX",
                screenWidth, -trainWidth
            ).apply {
                this.duration = duration
                repeatCount = ValueAnimator.INFINITE
                interpolator = android.view.animation.LinearInterpolator()
                start()
            }

            // Build sleepers (small dashes on the track) if not yet built
            if (sleepers.childCount == 0) {
                val density = resources.displayMetrics.density
                val dashWidth = (12 * density).toInt()
                val dashSpacing = (10 * density).toInt()
                val totalWidth = (screenWidth * 2).toInt()
                var x = 0
                while (x < totalWidth) {
                    val dash = View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(dashWidth, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                            marginEnd = dashSpacing
                        }
                        setBackgroundColor(0xFF374151.toInt())
                    }
                    sleepers.addView(dash)
                    x += dashWidth + dashSpacing
                }
            }

            // Animate sleepers scrolling right-to-left (parallax illusion of train moving)
            val sleeperShift = (22 * resources.displayMetrics.density)  // one dash + gap
            sleepersAnimator = ValueAnimator.ofFloat(0f, -sleeperShift).apply {
                this.duration = if (slow) 1200L else 600L
                repeatCount = ValueAnimator.INFINITE
                interpolator = android.view.animation.LinearInterpolator()
                addUpdateListener { sleepers.translationX = it.animatedValue as Float }
                start()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        trainAnimator?.cancel()
        sleepersAnimator?.cancel()
    }
}