package com.vrsandbox.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity(), SensorEventListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val startupAudio = StartupAudio()
    private val sandbox = PhysicsSandboxEngine(startupAudio)

    private lateinit var sensorManager: SensorManager
    private var gyroSensor: Sensor? = null
    private var lastGyroTimestampNs: Long = 0L

    private lateinit var glSurfaceView: GLSurfaceView
    private lateinit var renderer: VRRenderer
    private lateinit var splashOverlay: FrameLayout
    private lateinit var menuOverlay: LinearLayout
    private lateinit var hudOverlay: LinearLayout
    private lateinit var statusText: TextView

    private var handTracker: MediaPipeHandTracker? = null
    private var handOverlayView: PolygonHandOverlayView? = null

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            initializeOptionalModules()
        } else {
            statusText.text = "Camera permission denied — gyro & buttons still active"
        }
    }

    private val splashTransitionRunnable = Runnable {
        if (!isFinishing && !isDestroyed) {
            showMenuScreen()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ControllerKeybindManager.load(this)

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        gyroSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

        renderer = VRRenderer(sandbox).apply {
            isStartupActive = true
        }

        glSurfaceView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }

        val rootLayout = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.BLACK)
        }

        rootLayout.addView(
            glSurfaceView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        handOverlayView = PolygonHandOverlayView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        rootLayout.addView(handOverlayView)

        splashOverlay = buildSplashOverlay()
        menuOverlay = buildMenuOverlay()
        hudOverlay = buildHudOverlay()

        rootLayout.addView(splashOverlay)
        rootLayout.addView(menuOverlay)
        rootLayout.addView(hudOverlay)

        setContentView(rootLayout)

        showSplashScreen()
        startupAudio.playStartupChime()
        mainHandler.postDelayed(splashTransitionRunnable, 2200L)

        ensureCameraPermission()
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_GYROSCOPE) return

        if (lastGyroTimestampNs != 0L) {
            val dtSeconds = (event.timestamp - lastGyroTimestampNs) / 1_000_000_000f
            // Integrate yaw rotation rate (rad/s -> deg/s)
            val yawDeltaDeg = Math.toDegrees(event.values[1].toDouble()).toFloat() * dtSeconds
            renderer.yawDeg = (renderer.yawDeg + yawDeltaDeg) % 360f
        }
        lastGyroTimestampNs = event.timestamp
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (ControllerKeybindManager.actionForKeyCode(keyCode)) {
            ControllerKeybindManager.GameAction.STRIKE -> {
                sandbox.performStrike(renderer.yawDeg)
                return true
            }
            ControllerKeybindManager.GameAction.GRAB_WEAPON -> {
                val nextWeapon = when (sandbox.equippedWeapon) {
                    PhysicsSandboxEngine.WeaponType.BLADE -> PhysicsSandboxEngine.WeaponType.HAMMER
                    PhysicsSandboxEngine.WeaponType.HAMMER -> PhysicsSandboxEngine.WeaponType.SPEAR
                    PhysicsSandboxEngine.WeaponType.SPEAR -> PhysicsSandboxEngine.WeaponType.BLADE
                }
                sandbox.spawnWeapon(nextWeapon)
                return true
            }
            ControllerKeybindManager.GameAction.RECENTER_GYRO -> {
                renderer.yawDeg = 0f
                lastGyroTimestampNs = 0L
                return true
            }
            null -> Unit
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun ensureCameraPermission() {
        val hasCamera = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        if (hasCamera) {
            initializeOptionalModules()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun initializeOptionalModules() {
        try {
            if (handTracker == null) {
                handTracker = MediaPipeHandTracker(this) { x, y, z, isPinching ->
                    mainHandler.post {
                        statusText.text = "Hand (${"%.2f".format(x)}, ${"%.2f".format(y)}, ${"%.2f".format(z)}) Pinch=$isPinching"
                        if (isPinching && !renderer.isStartupActive) {
                            sandbox.performStrike(renderer.yawDeg)
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            mainHandler.post {
                statusText.text = "Hand tracker init note: ${t.message}"
            }
        }
    }

    private fun buildSplashOverlay(): FrameLayout {
        return FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.parseColor("#07090F"))

            val container = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            }

            val sparkleLogo = TextView(context).apply {
                text = "✦"
                textSize = 56f
                setTextColor(Color.parseColor("#7AA2F7"))
                gravity = Gravity.CENTER
            }

            val titleText = TextView(context).apply {
                text = "GORE GROUND V2"
                textSize = 22f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(0, 16, 0, 0)
            }

            container.addView(sparkleLogo)
            container.addView(titleText)
            addView(container)
        }
    }

    private fun buildMenuOverlay(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#CC090D16"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )

            val header = TextView(context).apply {
                text = "VR SANDBOX MENU"
                textSize = 24f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 24)
            }

            val goreButton = Button(context).apply {
                text = "GORE: ${sandbox.goreLevel.label}"
                setOnClickListener {
                    sandbox.goreLevel = when (sandbox.goreLevel) {
                        PhysicsSandboxEngine.GoreLevel.LOW -> PhysicsSandboxEngine.GoreLevel.MEDIUM
                        PhysicsSandboxEngine.GoreLevel.MEDIUM -> PhysicsSandboxEngine.GoreLevel.HIGH
                        PhysicsSandboxEngine.GoreLevel.HIGH -> PhysicsSandboxEngine.GoreLevel.LOW
                    }
                    text = "GORE: ${sandbox.goreLevel.label}"
                }
            }

            val playButton = Button(context).apply {
                text = "▶ PLAY / ENTER ARENA"
                textSize = 18f
                setPadding(36, 20, 36, 20)
                setOnClickListener {
                    enterArena()
                }
            }

            addView(header)
            addView(goreButton)
            addView(playButton)
        }
    }

    private fun buildHudOverlay(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP or Gravity.START
            visibility = View.GONE
            setPadding(24, 24, 24, 24)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )

            val buttonRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }

            val strikeButton = Button(context).apply {
                text = "STRIKE"
                setOnClickListener {
                    sandbox.performStrike(renderer.yawDeg)
                }
            }

            val weaponButton = Button(context).apply {
                text = "WEAPON"
                setOnClickListener {
                    val nextWeapon = when (sandbox.equippedWeapon) {
                        PhysicsSandboxEngine.WeaponType.BLADE -> PhysicsSandboxEngine.WeaponType.HAMMER
                        PhysicsSandboxEngine.WeaponType.HAMMER -> PhysicsSandboxEngine.WeaponType.SPEAR
                        PhysicsSandboxEngine.WeaponType.SPEAR -> PhysicsSandboxEngine.WeaponType.BLADE
                    }
                    sandbox.spawnWeapon(nextWeapon)
                    text = "WEAPON: ${nextWeapon.displayName}"
                }
            }

            val resetButton = Button(context).apply {
                text = "RESET"
                setOnClickListener {
                    sandbox.resetDummy()
                }
            }

            statusText = TextView(context).apply {
                text = "Gyro + Hand Tracking Ready"
                setTextColor(Color.WHITE)
                textSize = 13f
                setPadding(0, 12, 0, 0)
            }

            buttonRow.addView(strikeButton)
            buttonRow.addView(weaponButton)
            buttonRow.addView(resetButton)

            addView(buttonRow)
            addView(statusText)
        }
    }

    private fun showSplashScreen() {
        renderer.isStartupActive = true
        splashOverlay.visibility = View.VISIBLE
        menuOverlay.visibility = View.GONE
        hudOverlay.visibility = View.GONE
    }

    private fun showMenuScreen() {
        renderer.isStartupActive = true
        splashOverlay.visibility = View.GONE
        menuOverlay.visibility = View.VISIBLE
        hudOverlay.visibility = View.GONE
    }

    private fun enterArena() {
        renderer.isStartupActive = false
        splashOverlay.visibility = View.GONE
        menuOverlay.visibility = View.GONE
        hudOverlay.visibility = View.VISIBLE
    }

    override fun onResume() {
        super.onResume()
        glSurfaceView.onResume()
        lastGyroTimestampNs = 0L
        gyroSensor?.let { sensor ->
            sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    override fun onPause() {
        gyroSensor?.let { sensor ->
            sensorManager.unregisterListener(this, sensor)
        }
        glSurfaceView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(splashTransitionRunnable)
        super.onDestroy()
    }
}
