package com.ironlog.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.sqrt

object NativeStepState {
    @Volatile var isRunning: Boolean = false
    @Volatile var isPaused: Boolean = false
    @Volatile var isDrivingAutoPaused: Boolean = false
    @Volatile var driveGuard: Boolean = true
    @Volatile var overlayVisible: Boolean = true
    @Volatile var steps: Int = 0
    @Volatile var distanceMeters: Double = 0.0
    @Volatile var speedKmh: Double = 0.0
    @Volatile var heightCm: Double = 180.0
    @Volatile var weightKg: Double = 80.0
    @Volatile var lastLat: Double? = null
    @Volatile var lastLon: Double? = null
    @Volatile var startedAtMs: Long = 0L
    val points: MutableList<Triple<Double, Double, Long>> = mutableListOf()

    fun strideMeters(): Double = (heightCm * 0.415) / 100.0

    fun estimatedKcal(): Double {
        val effectiveKm = maxOf(distanceMeters / 1000.0, (steps * strideMeters()) / 1000.0)
        return effectiveKm * weightKg * 0.72
    }

    fun resetSession() {
        steps = 0
        distanceMeters = 0.0
        speedKmh = 0.0
        isDrivingAutoPaused = false
        startedAtMs = if (isRunning) System.currentTimeMillis() else 0L
        synchronized(points) { points.clear() }
    }

    fun toJson(): String {
        val obj = JSONObject()
        obj.put("isRunning", isRunning)
        obj.put("isPaused", isPaused)
        obj.put("isDrivingAutoPaused", isDrivingAutoPaused)
        obj.put("overlayVisible", overlayVisible)
        obj.put("steps", steps)
        obj.put("distanceMeters", distanceMeters)
        obj.put("speedKmh", speedKmh)
        obj.put("kcal", estimatedKcal())
        obj.put("startedAtMs", startedAtMs)
        if (lastLat != null && lastLon != null) {
            obj.put("lastLat", lastLat)
            obj.put("lastLon", lastLon)
        }
        val arr = JSONArray()
        synchronized(points) {
            for (p in points) {
                val pt = JSONObject()
                pt.put("lat", p.first)
                pt.put("lon", p.second)
                pt.put("ts", p.third)
                arr.put(pt)
            }
        }
        obj.put("points", arr)
        return obj.toString()
    }
}

class StepOverlayService : Service(), SensorEventListener, LocationListener {

    companion object {
        const val CHANNEL_ID = "ironlog_step_channel"
        const val NOTIF_ID = 1001
        const val ACTION_START = "com.ironlog.ACTION_START"
        const val ACTION_STOP = "com.ironlog.ACTION_STOP"
        const val ACTION_TOGGLE_PAUSE = "com.ironlog.ACTION_TOGGLE_PAUSE"
        const val ACTION_TOGGLE_OVERLAY = "com.ironlog.ACTION_TOGGLE_OVERLAY"
        const val ACTION_RESET = "com.ironlog.ACTION_RESET"
        const val EXTRA_HEIGHT = "heightCm"
        const val EXTRA_WEIGHT = "weightKg"
    }

    private lateinit var sensorManager: SensorManager
    private lateinit var locationManager: LocationManager
    private lateinit var windowManager: WindowManager

    private var usingHardwareCounter = false
    private var lastRawStepCounter: Float = -1f
    private var gravityEma = 9.81
    private var lastAccelStepTs = 0L
    private var lastLocation: Location? = null

    private var overlayRoot: View? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var isExpanded = false

    private var circleView: TextView? = null
    private var expandedBox: LinearLayout? = null
    private var txtSteps: TextView? = null
    private var txtDetails: TextView? = null
    private var txtMode: TextView? = null
    private var btnPause: Button? = null

    override fun onCreate() {
        super.onCreate()
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopTrackingAndSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PAUSE -> {
                NativeStepState.isPaused = !NativeStepState.isPaused
                if (!NativeStepState.isPaused) NativeStepState.isDrivingAutoPaused = false
                updateUiAndNotification()
                return START_STICKY
            }
            ACTION_TOGGLE_OVERLAY -> {
                NativeStepState.overlayVisible = !NativeStepState.overlayVisible
                if (NativeStepState.overlayVisible) attachOverlayIfAllowed() else removeOverlay()
                updateUiAndNotification()
                return START_STICKY
            }
            ACTION_RESET -> {
                NativeStepState.resetSession()
                lastLocation = null
                updateUiAndNotification()
                return START_STICKY
            }
            else -> {
                val h = intent?.getDoubleExtra(EXTRA_HEIGHT, 0.0) ?: 0.0
                val w = intent?.getDoubleExtra(EXTRA_WEIGHT, 0.0) ?: 0.0
                if (h > 80.0) NativeStepState.heightCm = h
                if (w > 25.0) NativeStepState.weightKg = w

                if (!NativeStepState.isRunning) {
                    NativeStepState.isRunning = true
                    NativeStepState.isPaused = false
                    NativeStepState.isDrivingAutoPaused = false
                    if (NativeStepState.startedAtMs == 0L) {
                        NativeStepState.startedAtMs = System.currentTimeMillis()
                    }
                    startForegroundTyped()
                    startSensors()
                    startLocationUpdates()
                }
                if (NativeStepState.overlayVisible) attachOverlayIfAllowed()
                updateUiAndNotification()
                return START_STICKY
            }
        }
    }

    private fun startForegroundTyped() {
        val notif = buildNotification()
        val hasLocation = hasPerm(android.Manifest.permission.ACCESS_FINE_LOCATION) ||
            hasPerm(android.Manifest.permission.ACCESS_COARSE_LOCATION)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            var fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
            if (hasLocation) {
                fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            }
            ServiceCompat.startForeground(this, NOTIF_ID, notif, fgsType)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val fgsType = if (hasLocation) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
            ServiceCompat.startForeground(this, NOTIF_ID, notif, fgsType)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun startSensors() {
        sensorManager.unregisterListener(this)
        lastRawStepCounter = -1f
        val stepCounter = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        if (stepCounter != null) {
            usingHardwareCounter = true
            sensorManager.registerListener(this, stepCounter, SensorManager.SENSOR_DELAY_UI)
        } else {
            usingHardwareCounter = false
            val accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (accel != null) {
                sensorManager.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME)
            }
        }
    }

    private fun startLocationUpdates() {
        if (!hasPerm(android.Manifest.permission.ACCESS_FINE_LOCATION) &&
            !hasPerm(android.Manifest.permission.ACCESS_COARSE_LOCATION)
        ) return
        try {
            locationManager.removeUpdates(this)
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    2500L,
                    3f,
                    this,
                    Looper.getMainLooper()
                )
            }
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!NativeStepState.isRunning) return

        if (usingHardwareCounter && event.sensor.type == Sensor.TYPE_STEP_COUNTER) {
            val total = event.values[0]
            if (lastRawStepCounter < 0f) {
                lastRawStepCounter = total
                return
            }
            val delta = (total - lastRawStepCounter).toInt()
            lastRawStepCounter = total
            if (delta > 0 && !NativeStepState.isPaused && !NativeStepState.isDrivingAutoPaused) {
                NativeStepState.steps += delta
                if (lastLocation == null) {
                    NativeStepState.distanceMeters += delta * NativeStepState.strideMeters()
                }
                updateUiAndNotification()
            }
        } else if (!usingHardwareCounter && event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
            if (NativeStepState.isPaused || NativeStepState.isDrivingAutoPaused) return
            val x = event.values[0].toDouble()
            val y = event.values[1].toDouble()
            val z = event.values[2].toDouble()
            val mag = sqrt(x * x + y * y + z * z)
            gravityEma = 0.90 * gravityEma + 0.10 * mag
            val diff = mag - gravityEma
            val now = System.currentTimeMillis()
            if (diff > 1.35 && now - lastAccelStepTs > 320L) {
                lastAccelStepTs = now
                NativeStepState.steps += 1
                if (lastLocation == null) {
                    NativeStepState.distanceMeters += NativeStepState.strideMeters()
                }
                updateUiAndNotification()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onLocationChanged(location: Location) {
        if (!NativeStepState.isRunning) return
        if (location.hasAccuracy() && location.accuracy > 50f) return

        NativeStepState.lastLat = location.latitude
        NativeStepState.lastLon = location.longitude

        val prev = lastLocation
        if (prev != null) {
            val dist = prev.distanceTo(location).toDouble()
            val dtSec = maxOf(0.5, (location.time - prev.time) / 1000.0)
            val speedMs = if (location.hasSpeed()) location.speed.toDouble() else dist / dtSec
            val speedKmh = speedMs * 3.6
            NativeStepState.speedKmh = speedKmh

            if (NativeStepState.driveGuard && speedKmh > 12.0) {
                NativeStepState.isDrivingAutoPaused = true
                lastLocation = location
                updateUiAndNotification()
                return
            } else if (NativeStepState.isDrivingAutoPaused && speedKmh < 9.0) {
                NativeStepState.isDrivingAutoPaused = false
            }

            if (!NativeStepState.isPaused && !NativeStepState.isDrivingAutoPaused) {
                if (dist >= 3.5 && dist / dtSec < 35.0) {
                    NativeStepState.distanceMeters += dist
                    synchronized(NativeStepState.points) {
                        NativeStepState.points.add(
                            Triple(location.latitude, location.longitude, location.time)
                        )
                        if (NativeStepState.points.size > 500) {
                            val thinned = NativeStepState.points.filterIndexed { i, _ ->
                                i % 2 == 0 || i == NativeStepState.points.lastIndex
                            }
                            NativeStepState.points.clear()
                            NativeStepState.points.addAll(thinned)
                        }
                    }
                    lastLocation = location
                }
            } else {
                lastLocation = location
            }
        } else {
            lastLocation = location
            if (!NativeStepState.isPaused) {
                synchronized(NativeStepState.points) {
                    NativeStepState.points.add(
                        Triple(location.latitude, location.longitude, location.time)
                    )
                }
            }
        }
        updateUiAndNotification()
    }

    private fun attachOverlayIfAllowed() {
        if (overlayRoot != null) return
        if (!Settings.canDrawOverlays(this)) return

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP or Gravity.START
        }

        // Collapsed circular pill at top of screen
        val circleBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.BLACK)
            setStroke(dp(2), Color.WHITE)
        }

        val circle = TextView(this).apply {
            text = formatShortSteps(NativeStepState.steps)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            background = circleBg
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
        }

        // Expanded brutalist detail card
        val cardBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(Color.BLACK)
            setStroke(dp(2), Color.WHITE)
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg
            setPadding(dp(12), dp(10), dp(12), dp(10))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(230), LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        val header = TextView(this).apply {
            text = "IRON.LOG // LIVE TRACKER"
            setTextColor(Color.LTGRAY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.MONOSPACE
        }

        val stepsTv = TextView(this).apply {
            text = "0 STEPS"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(0, dp(4), 0, dp(2))
        }

        val detailsTv = TextView(this).apply {
            text = "0.00 KM | 0.0 KCAL"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
        }

        val modeTv = TextView(this).apply {
            text = "ACTIVE // 0.0 KM/H"
            setTextColor(Color.LTGRAY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(2), 0, dp(8))
        }

        val pauseBtn = makeBrutalButton("PAUSE (STILL / DRIVE)", inverted = false).apply {
            setOnClickListener {
                NativeStepState.isPaused = !NativeStepState.isPaused
                if (!NativeStepState.isPaused) NativeStepState.isDrivingAutoPaused = false
                updateUiAndNotification()
            }
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, 0)
        }

        val openBtn = makeBrutalButton("MAXIMIZE", inverted = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f).apply { rightMargin = dp(6) }
            setOnClickListener {
                setExpandedState(false)
                val openIntent = Intent(this@StepOverlayService, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                startActivity(openIntent)
            }
        }

        val minBtn = makeBrutalButton("CIRCLE", inverted = false).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f)
            setOnClickListener { setExpandedState(false) }
        }

        btnRow.addView(openBtn)
        btnRow.addView(minBtn)

        card.addView(header)
        card.addView(stepsTv)
        card.addView(detailsTv)
        card.addView(modeTv)
        card.addView(pauseBtn)
        card.addView(btnRow)

        container.addView(circle)
        container.addView(card)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(90)
        }

        // Drag or tap the circle to expand
        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        circle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x
                    initY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 8 || abs(dy) > 8) moved = true
                    params.x = initX + dx
                    params.y = initY + dy
                    try { windowManager.updateViewLayout(container, params) } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) setExpandedState(true)
                    true
                }
                else -> false
            }
        }

        circleView = circle
        expandedBox = card
        txtSteps = stepsTv
        txtDetails = detailsTv
        txtMode = modeTv
        btnPause = pauseBtn
        overlayRoot = container
        overlayParams = params

        try {
            windowManager.addView(container, params)
        } catch (_: Exception) {
            overlayRoot = null
        }
    }

    private fun setExpandedState(expand: Boolean) {
        isExpanded = expand
        circleView?.visibility = if (expand) View.GONE else View.VISIBLE
        expandedBox?.visibility = if (expand) View.VISIBLE else View.GONE
        overlayRoot?.let { root ->
            overlayParams?.let { params ->
                try { windowManager.updateViewLayout(root, params) } catch (_: Exception) {}
            }
        }
    }

    private fun removeOverlay() {
        overlayRoot?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }
        overlayRoot = null
        overlayParams = null
        circleView = null
        expandedBox = null
        isExpanded = false
    }

    private fun makeBrutalButton(label: String, inverted: Boolean): Button {
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(if (inverted) Color.WHITE else Color.BLACK)
            setStroke(dp(1), Color.WHITE)
        }
        return Button(this).apply {
            text = label
            setTextColor(if (inverted) Color.BLACK else Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            background = bg
            minHeight = dp(38)
            minimumHeight = dp(38)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(38)
            )
        }
    }

    private fun updateUiAndNotification() {
        val km = NativeStepState.distanceMeters / 1000.0
        val kcal = NativeStepState.estimatedKcal()
        val statusText = when {
            NativeStepState.isPaused -> "PAUSED (STILL / DRIVE)"
            NativeStepState.isDrivingAutoPaused -> "AUTO-PAUSED (>12 KM/H)"
            else -> String.format("ACTIVE // %.1f KM/H", NativeStepState.speedKmh)
        }

        circleView?.post {
            circleView?.text = if (NativeStepState.isPaused || NativeStepState.isDrivingAutoPaused) {
                "OFF"
            } else {
                formatShortSteps(NativeStepState.steps)
            }
            txtSteps?.text = "${NativeStepState.steps} STEPS"
            txtDetails?.text = String.format("%.2f KM | %.1f KCAL", km, kcal)
            txtMode?.text = statusText
            btnPause?.text = if (NativeStepState.isPaused) "RESUME WALKING" else "PAUSE (STILL / DRIVE)"
        }

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val pauseIntent = PendingIntent.getService(
            this, 1,
            Intent(this, StepOverlayService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val bubbleIntent = PendingIntent.getService(
            this, 2,
            Intent(this, StepOverlayService::class.java).setAction(ACTION_TOGGLE_OVERLAY),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this, 3,
            Intent(this, StepOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val km = NativeStepState.distanceMeters / 1000.0
        val kcal = NativeStepState.estimatedKcal()
        val stateTag = when {
            NativeStepState.isPaused -> "PAUSED"
            NativeStepState.isDrivingAutoPaused -> "DRIVE-PAUSED"
            else -> "LIVE"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("IRON.LOG [$stateTag] // ${NativeStepState.steps} STEPS")
            .setContentText(String.format("%.2f KM  |  %.1f KCAL  |  TAP TO OPEN", km, kcal))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .addAction(0, if (NativeStepState.isPaused) "RESUME" else "PAUSE", pauseIntent)
            .addAction(0, if (NativeStepState.overlayVisible) "HIDE BUBBLE" else "SHOW BUBBLE", bubbleIntent)
            .addAction(0, "STOP", stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "IRON.LOG Live Step Tracker",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Persistent live step counter, distance, and calories"
            setShowBadge(false)
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
    }

    private fun stopTrackingAndSelf() {
        NativeStepState.isRunning = false
        NativeStepState.isPaused = false
        NativeStepState.isDrivingAutoPaused = false
        sensorManager.unregisterListener(this)
        try { locationManager.removeUpdates(this) } catch (_: Exception) {}
        removeOverlay()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        sensorManager.unregisterListener(this)
        try { locationManager.removeUpdates(this) } catch (_: Exception) {}
        removeOverlay()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun hasPerm(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    private fun formatShortSteps(steps: Int): String {
        return if (steps >= 1000) String.format("%.1fK", steps / 1000.0) else steps.toString()
    }
}
