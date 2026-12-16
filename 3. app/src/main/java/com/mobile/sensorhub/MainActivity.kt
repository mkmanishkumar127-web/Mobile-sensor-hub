package com.mobile.sensorhub

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

class MainActivity : AppCompatActivity(), SensorEventListener, LocationListener {

    private lateinit var sensorManager: SensorManager
    private lateinit var locationManager: LocationManager
    private lateinit var cameraManager: CameraManager
    private var torchCameraId: String? = null
    private var torchEnabled = false

    private val activeStates = mutableMapOf<String, Boolean>()
    private val valueViews = mutableMapOf<String, TextView>()
    private val actionButtons = mutableMapOf<String, Button>()

    private val accelValues = FloatArray(3)
    private val magnetValues = FloatArray(3)
    private var hasAccel = false
    private var hasMagnet = false

    private var audioRecord: AudioRecord? = null
    private var micRunning = false
    private var gpsRunning = false

    private val permRequestCode = 101

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        cameraManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        torchCameraId = cameraManager.cameraIdList.firstOrNull()

        val root = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#090D16"))
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 48, 36, 64)
        }

        val title = TextView(this).apply {
            text = "Mobile Sensor Hub"
            textSize = 24f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
        }
        val subtitle = TextView(this).apply {
            text = "Har sensor apne asli naam, kaam aur Android security permissions ke saath"
            textSize = 13f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, 6, 0, 24)
        }

        val permBtn = Button(this).apply {
            text = "Grant All Phone Permissions"
            setTextColor(Color.parseColor("#022C22"))
            setTypeface(null, Typeface.BOLD)
            background = pillDrawable("#38BDF8")
            setPadding(24, 24, 24, 24)
            setOnClickListener { requestAllRuntimePermissions() }
        }
        actionButtons["all_perms"] = permBtn

        container.addView(title)
        container.addView(subtitle)
        container.addView(permBtn)

        addSensorCard(
            container, "compass", "Compass (Magnetometer)",
            "Kaam: Earth ke magnetic field se sahi disha (North, South, East, West) aur degree angle batata hai.",
            "Start Compass"
        ) { toggleHardwareSensor("compass", Sensor.TYPE_MAGNETIC_FIELD, Sensor.TYPE_ACCELEROMETER) }

        addSensorCard(
            container, "level", "Spirit Level & Tilt (Accelerometer)",
            "Kaam: Surface seedhi (flat) hai ya tedhi, aur phone ka X/Y/Z tilt angle check karta hai.",
            "Start Level"
        ) { toggleHardwareSensor("level", Sensor.TYPE_ACCELEROMETER) }

        addSensorCard(
            container, "gyro", "Gyroscope (3-Axis Rotation)",
            "Kaam: Phone ke 3D ghumne (spin/rotation) ki speed measure karta hai.",
            "Start Gyro"
        ) { toggleHardwareSensor("gyro", Sensor.TYPE_GYROSCOPE) }

        addSensorCard(
            container, "proximity", "Proximity Sensor (Near / Far)",
            "Kaam: Call ke dauran kaan ke paas aane par screen auto-OFF karne ke kaam aata hai.",
            "Start Proximity"
        ) { toggleHardwareSensor("proximity", Sensor.TYPE_PROXIMITY) }

        addSensorCard(
            container, "light", "Ambient Light Sensor (Lux)",
            "Kaam: Aas-paas ki roshni (Lux) naap kar auto-brightness adjust karne ke kaam aata hai.",
            "Start Light"
        ) { toggleHardwareSensor("light", Sensor.TYPE_LIGHT) }

        addSensorCard(
            container, "pedometer", "Pedometer (Step Counter)",
            "Kaam: Chalne par aapke kadam (steps) count karta hai.",
            "Start Steps"
        ) { toggleHardwareSensor("pedometer", Sensor.TYPE_STEP_COUNTER) }

        addSensorCard(
            container, "gps", "GPS, Speed & Altitude",
            "Kaam: Satellites se exact location, speed (km/h), aur altitude batata hai.",
            "Start GPS"
        ) { toggleGps() }

        addSensorCard(
            container, "mic", "Sound / Decibel Meter (Mic)",
            "Kaam: Aas-paas ke shor ko Decibels (dB) mein measure karta hai.",
            "Start Mic"
        ) { toggleMic() }

        addSensorCard(
            container, "torch", "Flashlight / Torch",
            "Kaam: Rear camera LED flash ko torch ki tarah ON/OFF karne ke liye.",
            "Torch OFF"
        ) { toggleTorch() }

        addSensorCard(
            container, "vibrate", "Vibration Motor (Haptics)",
            "Kaam: Phone ki vibration motor ko pulse test ke liye chalata hai.",
            "Test Vibrate"
        ) { triggerVibrate() }

        addSensorCard(
            container, "battery", "Battery & Power Monitor",
            "Kaam: Battery percentage aur charging status dikhata hai.",
            "Check Battery"
        ) { updateBatteryInfo() }

        addSensorCard(
            container, "network", "Network & Signal Info",
            "Kaam: WiFi / 4G / 5G connectivity status check karta hai.",
            "Check Network"
        ) { updateNetworkInfo() }

        root.addView(container)
        setContentView(root)

        updateBatteryInfo()
        updateNetworkInfo()
    }

    private fun addSensorCard(
        parent: LinearLayout,
        key: String,
        titleText: String,
        descText: String,
        btnLabel: String,
        onClick: () -> Unit
    ) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardDrawable()
            setPadding(32, 28, 32, 28)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.setMargins(0, 24, 0, 0)
            layoutParams = lp
        }

        val header = TextView(this).apply {
            text = titleText
            textSize = 16f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
        }
        val desc = TextView(this).apply {
            text = descText
            textSize = 12f
            setTextColor(Color.parseColor("#CBD5E1"))
            setPadding(0, 8, 0, 14)
        }
        val valueTv = TextView(this).apply {
            text = "Status: Inactive"
            textSize = 14f
            setTextColor(Color.parseColor("#38BDF8"))
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, 16)
        }
        val btn = Button(this).apply {
            text = btnLabel
            textSize = 13f
            setTextColor(Color.parseColor("#93C5FD"))
            setTypeface(null, Typeface.BOLD)
            background = pillDrawable("#1E293B")
            gravity = Gravity.CENTER
            setOnClickListener { onClick() }
        }

        valueViews[key] = valueTv
        actionButtons[key] = btn
        activeStates[key] = false

        card.addView(header)
        card.addView(desc)
        card.addView(valueTv)
        card.addView(btn)
        parent.addView(card)
    }

    private fun setButtonColor(key: String, isActive: Boolean, label: String) {
        activeStates[key] = isActive
        val btn = actionButtons[key] ?: return
        btn.text = label
        if (isActive) {
            btn.background = pillDrawable("#10B981")
            btn.setTextColor(Color.parseColor("#022C22"))
        } else {
            btn.background = pillDrawable("#1E293B")
            btn.setTextColor(Color.parseColor("#93C5FD"))
        }
    }

    private fun toggleHardwareSensor(key: String, vararg types: Int) {
        val currentlyActive = activeStates[key] == true
        if (currentlyActive) {
            setButtonColor(key, false, "Stopped")
            valueViews[key]?.text = "Status: Stopped"
            refreshSensorRegistrations()
            return
        }

        var available = false
        for (t in types) {
            if (sensorManager.getDefaultSensor(t) != null) {
                available = true
            }
        }
        if (!available) {
            valueViews[key]?.text = "Hardware sensor not found on this device"
            setButtonColor(key, false, "Unavailable")
            return
        }

        setButtonColor(key, true, "Active (Live)")
        refreshSensorRegistrations()
    }

    private fun refreshSensorRegistrations() {
        sensorManager.unregisterListener(this)
        val neededTypes = mutableSetOf<Int>()
        if (activeStates["compass"] == true) {
            neededTypes.add(Sensor.TYPE_MAGNETIC_FIELD)
            neededTypes.add(Sensor.TYPE_ACCELEROMETER)
        }
        if (activeStates["level"] == true) neededTypes.add(Sensor.TYPE_ACCELEROMETER)
        if (activeStates["gyro"] == true) neededTypes.add(Sensor.TYPE_GYROSCOPE)
        if (activeStates["proximity"] == true) neededTypes.add(Sensor.TYPE_PROXIMITY)
        if (activeStates["light"] == true) neededTypes.add(Sensor.TYPE_LIGHT)
        if (activeStates["pedometer"] == true) neededTypes.add(Sensor.TYPE_STEP_COUNTER)

        for (type in neededTypes) {
            sensorManager.getDefaultSensor(type)?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                System.arraycopy(event.values, 0, accelValues, 0, 3)
                hasAccel = true
                if (activeStates["level"] == true) {
                    valueViews["level"]?.text = String.format(
                        "X: %.2f  Y: %.2f  Z: %.2f m/s²",
                        event.values[0], event.values[1], event.values[2]
                    )
                }
                if (activeStates["compass"] == true && hasMagnet) updateCompassHeading()
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                System.arraycopy(event.values, 0, magnetValues, 0, 3)
                hasMagnet = true
                if (activeStates["compass"] == true && hasAccel) updateCompassHeading()
            }
            Sensor.TYPE_GYROSCOPE -> {
                if (activeStates["gyro"] == true) {
                    val deg = 57.2958f
                    valueViews["gyro"]?.text = String.format(
                        "Spin X: %.1f°/s  Y: %.1f°/s  Z: %.1f°/s",
                        abs(event.values[0] * deg),
                        abs(event.values[1] * deg),
                        abs(event.values[2] * deg)
                    )
                }
            }
            Sensor.TYPE_PROXIMITY -> {
                if (activeStates["proximity"] == true) {
                    val dist = event.values[0]
                    val maxRange = event.sensor.maximumRange
                    val status = if (dist < maxRange) "NEAR" else "FAR"
                    valueViews["proximity"]?.text = String.format("%s (%.1f cm)", status, dist)
                }
            }
            Sensor.TYPE_LIGHT -> {
                if (activeStates["light"] == true) {
                    valueViews["light"]?.text = String.format("%.0f Lux", event.values[0])
                }
            }
            Sensor.TYPE_STEP_COUNTER -> {
                if (activeStates["pedometer"] == true) {
                    valueViews["pedometer"]?.text = String.format("Total Steps: %.0f", event.values[0])
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun updateCompassHeading() {
        val r = FloatArray(9)
        val i = FloatArray(9)
        if (SensorManager.getRotationMatrix(r, i, accelValues, magnetValues)) {
            val orientation = FloatArray(3)
            SensorManager.getOrientation(r, orientation)
            val deg = ((Math.toDegrees(orientation[0].toDouble()) + 360) % 360).toInt()
            val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
            val dir = dirs[((deg + 22) / 45) % 8]
            valueViews["compass"]?.text = "Heading: $deg° ($dir)"
        }
    }

    private fun toggleGps() {
        if (gpsRunning) {
            locationManager.removeUpdates(this)
            gpsRunning = false
            setButtonColor("gps", false, "Start GPS")
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestAllRuntimePermissions()
            return
        }
        locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 1f, this)
        gpsRunning = true
        setButtonColor("gps", true, "GPS Active")
        valueViews["gps"]?.text = "Waiting for satellite fix..."
    }

    override fun onLocationChanged(loc: Location) {
        val kmh = loc.speed * 3.6f
        valueViews["gps"]?.text = String.format(
            "Lat: %.5f, Lng: %.5f\nSpeed: %.1f km/h | Alt: %.0f m",
            loc.latitude, loc.longitude, kmh, loc.altitude
        )
    }

    private fun toggleMic() {
        if (micRunning) {
            micRunning = false
            audioRecord?.stop()
            audioRecord?.release()
            audioRecord = null
            setButtonColor("mic", false, "Start Mic")
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestAllRuntimePermissions()
            return
        }
        val bufSize = AudioRecord.getMinBufferSize(
            44100, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        audioRecord = AudioRecord(
            MediaRecorder.AudioSource.MIC, 44100,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize
        )
        audioRecord?.startRecording()
        micRunning = true
        setButtonColor("mic", true, "Mic Active")

        thread {
            val buf = ShortArray(bufSize)
            while (micRunning) {
                val read = audioRecord?.read(buf, 0, buf.size) ?: 0
                if (read > 0) {
                    var sumSq = 0.0
                    for (j in 0 until read) sumSq += buf[j].toDouble() * buf[j].toDouble()
                    val rms = sqrt(sumSq / read)
                    val db = if (rms > 1.0) (20 * log10(rms)).toInt() else 0
                    runOnUiThread {
                        valueViews["mic"]?.text = "Sound Level: ~$db dB"
                    }
                }
                Thread.sleep(150)
            }
        }
    }

    private fun toggleTorch() {
        val id = torchCameraId ?: return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestAllRuntimePermissions()
            return
        }
        torchEnabled = !torchEnabled
        cameraManager.setTorchMode(id, torchEnabled)
        setButtonColor("torch", torchEnabled, if (torchEnabled) "Torch ON" else "Torch OFF")
        valueViews["torch"]?.text = if (torchEnabled) "Flashlight is ON" else "Flashlight is OFF"
    }

    private fun triggerVibrate() {
        val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        v.vibrate(VibrationEffect.createOneShot(250, VibrationEffect.DEFAULT_AMPLITUDE))
        setButtonColor("vibrate", true, "Vibrating!")
        valueViews["vibrate"]?.text = "Haptic pulse sent (250 ms)"
        actionButtons["vibrate"]?.postDelayed({
            setButtonColor("vibrate", false, "Test Vibrate")
        }, 700)
    }

    private fun updateBatteryInfo() {
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val pct = if (level >= 0) (level * 100) / scale else 0
        valueViews["battery"]?.text = "Battery: $pct% (${if (charging) "Charging" else "On Battery"})"
        setButtonColor("battery", true, "Battery Live")
    }

    private fun updateNetworkInfo() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork
        val caps = cm.getNetworkCapabilities(net)
        val type = when {
            caps == null -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi Connected"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data Connected"
            else -> "Online"
        }
        valueViews["network"]?.text = "Network: $type"
        setButtonColor("network", caps != null, if (caps != null) "Online" else "Offline")
    }

    private fun requestAllRuntimePermissions() {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            perms.add(Manifest.permission.ACTIVITY_RECOGNITION)
        }
        ActivityCompat.requestPermissions(this, perms.toTypedArray(), permRequestCode)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == permRequestCode) {
            val allGranted = grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }
            setButtonColor("all_perms", allGranted, if (allGranted) "Permissions Synced" else "Grant All Phone Permissions")
            Toast.makeText(
                this,
                if (allGranted) "All phone permissions granted!" else "Some permissions denied — allow in Settings",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
    }

    override fun onResume() {
        super.onResume()
        refreshSensorRegistrations()
    }

    private fun cardDrawable(): GradientDrawable = GradientDrawable().apply {
        setColor(Color.parseColor("#111827"))
        cornerRadius = 28f
        setStroke(2, Color.parseColor("#1E293B"))
    }

    private fun pillDrawable(hex: String): GradientDrawable = GradientDrawable().apply {
        setColor(Color.parseColor(hex))
        cornerRadius = 20f
    }
}
