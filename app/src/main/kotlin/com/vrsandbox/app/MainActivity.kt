package com.vrsandbox.app

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity(), SensorEventListener {
    private lateinit var glSurfaceView: GLSurfaceView
    private lateinit var sensorManager: SensorManager
    private var gyroSensor: Sensor? = null

    private val sandbox = PhysicsSandboxEngine()
    private val renderer = VRRenderer(sandbox)
    private var lastGyroNs: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        glSurfaceView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
        setContentView(glSurfaceView)

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        gyroSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    }

    override fun onResume() {
        super.onResume()
        glSurfaceView.onResume()
        gyroSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
        glSurfaceView.onPause()
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_GYROSCOPE) return
        if (lastGyroNs != 0L) {
            val dt = (event.timestamp - lastGyroNs) / 1_000_000_000f
            renderer.yawDeg += Math.toDegrees((event.values[1] * dt).toDouble()).toFloat()
            renderer.pitchDeg = (renderer.pitchDeg + Math.toDegrees((event.values[0] * dt).toDouble()).toFloat())
                .coerceIn(-85f, 85f)
        }
        lastGyroNs = event.timestamp
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.util.Locale

class MainActivity : AppCompatActivity(), SensorEventListener {

    private lateinit var glSurfaceView: GLSurfaceView
    private lateinit var sensorManager: SensorManager
    private var gyroSensor: Sensor? = null

    private val audio = StartupAudio()
    private val sandbox = PhysicsSandboxEngine(audio)
    private val renderer = VRRenderer(sandbox)

    private lateinit var startupOverlay: FrameLayout
    private lateinit var hudStatusText: TextView
    private lateinit var respawnBannerText: TextView
    private lateinit var menuScrollView: ScrollView

    private val uiHandler = Handler(Looper.getMainLooper())
    private var lastGyroTimestampNs: Long = 0L
    private var selectedWeapon: PhysicsSandboxEngine.WeaponType = PhysicsSandboxEngine.WeaponType.BLADE

    private val hudUpdater = object : Runnable {
        override fun run() {
            refreshHud()
            uiHandler.postDelayed(this, 100L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val rootLayout = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        // 1. OpenGL ES 2.0 Stereoscopic VR View
        glSurfaceView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
        rootLayout.addView(
            glSurfaceView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // 2. Left Virtual Joystick (Bottom-Left)
        val joystickView = createLeftJoystickView()
        rootLayout.addView(
            joystickView,
            FrameLayout.LayoutParams(240, 240).apply {
                gravity = Gravity.BOTTOM or Gravity.START
                setMargins(36, 36, 36, 36)
            }
        )

        // 3. Top-Center Status & 3-Second Respawn Indicator
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(16, 12, 16, 12)
        }

        hudStatusText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            setBackgroundColor(Color.argb(140, 15, 18, 26))
            setPadding(16, 8, 16, 8)
        }
        topBar.addView(hudStatusText)

        respawnBannerText = TextView(this).apply {
            setTextColor(Color.rgb(255, 85, 85))
            textSize = 16f
            setBackgroundColor(Color.argb(185, 45, 5, 5))
            setPadding(20, 8, 20, 8)
            visibility = View.GONE
        }
        topBar.addView(respawnBannerText)

        rootLayout.addView(
            topBar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                topMargin = 14
            }
        )

        // 4. Right-Side Action Controls: Strike + Menu Toggle + Settings/Weapon Drawer
        val actionColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }

        val strikeBtn = Button(this).apply {
            text = "STRIKE"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(185, 38, 38))
            setOnClickListener {
                sandbox.performStrike(renderer.yawDeg, selectedWeapon)
                refreshHud()
            }
        }
        actionColumn.addView(strikeBtn, LinearLayout.LayoutParams(190, 96).apply {
            bottomMargin = 14
        })

        val menuToggleBtn = Button(this).apply {
            text = "MENU"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(42, 68, 118))
            setOnClickListener {
                menuScrollView.visibility =
                    if (menuScrollView.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        }
        actionColumn.addView(menuToggleBtn, LinearLayout.LayoutParams(190, 84))

        rootLayout.addView(
            actionColumn,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                setMargins(24, 24, 24, 24)
            }
        )

        menuScrollView = createSettingsAndWeaponMenu()
        menuScrollView.visibility = View.GONE
        rootLayout.addView(
            menuScrollView,
            FrameLayout.LayoutParams(440, FrameLayout.LayoutParams.MATCH_PARENT).apply {
                gravity = Gravity.TOP or Gravity.END
                setMargins(16, 16, 224, 16)
            }
        )

        // 5. Gemini Startup Splash Overlay
        startupOverlay = createGeminiStartupOverlay {
            dismissStartupOverlay()
        }
        rootLayout.addView(
            startupOverlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        setContentView(rootLayout)

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        gyroSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

        // Start Gemini startup chime and auto-advance into Arena after 1.8s
        renderer.isStartupActive = true
        audio.playStartupChime()
        uiHandler.postDelayed({ dismissStartupOverlay() }, 1800L)
        uiHandler.post(hudUpdater)
    }

    private fun dismissStartupOverlay() {
        if (!renderer.isStartupActive) return
        renderer.isStartupActive = false
        startupOverlay.visibility = View.GONE
        refreshHud()
    }

    private fun createGeminiStartupOverlay(onEnter: () -> Unit): FrameLayout {
        return FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(8, 10, 18))
            isClickable = true
            setOnClickListener { onEnter() }

            val box = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(32, 32, 32, 32)
            }

            val titleView = TextView(context).apply {
                text = "GEMINI VR SANDBOX"
                textSize = 26f
                setTextColor(Color.rgb(138, 180, 248))
                gravity = Gravity.CENTER
            }
            box.addView(titleView)

            val subtitleView = TextView(context).apply {
                text = "Powered by Gemini • Tap to enter Arena"
                textSize = 14f
                setTextColor(Color.rgb(200, 210, 230))
                gravity = Gravity.CENTER
                setPadding(0, 12, 0, 0)
            }
            box.addView(subtitleView)

            addView(
                box,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            )
        }
    }

    private fun createLeftJoystickView(): FrameLayout {
        val pad = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(95, 255, 255, 255))
                setStroke(4, Color.argb(180, 138, 180, 248))
            }
        }

        val knob = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(210, 138, 180, 248))
            }
        }
        pad.addView(knob, FrameLayout.LayoutParams(84, 84, Gravity.CENTER))

        pad.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    val radius = (view.width * 0.5f).coerceAtLeast(1f)
                    val dx = event.x - radius
                    val dy = event.y - radius
                    val maxOffset = radius * 0.65f
                    val dist = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
                    val scale = if (dist > maxOffset && dist > 0f) maxOffset / dist else 1f

                    val clampedX = dx * scale
                    val clampedY = dy * scale

                    knob.translationX = clampedX
                    knob.translationY = clampedY

                    sandbox.joystickX = (clampedX / maxOffset).coerceIn(-1f, 1f)
                    sandbox.joystickY = (-clampedY / maxOffset).coerceIn(-1f, 1f)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    knob.translationX = 0f
                    knob.translationY = 0f
                    sandbox.joystickX = 0f
                    sandbox.joystickY = 0f
                    true
                }
                else -> false
            }
        }

        return pad
    }

    private fun createSettingsAndWeaponMenu(): ScrollView {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.argb(225, 16, 20, 30))
            setPadding(20, 20, 20, 20)
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        fun addSectionTitle(text: String) {
            container.addView(TextView(context).apply {
                this.text = text
                textSize = 15f
                setTextColor(Color.rgb(138, 180, 248))
                setPadding(0, 12, 0, 6)
            })
        }

        addSectionTitle("CAMERA & GRAPHICS")

        val camQualityBtn = Button(context).apply {
            text = "Camera Quality: HIGH"
            setOnClickListener {
                sandbox.cameraQualityIndex = (sandbox.cameraQualityIndex + 1) % 2
                text = if (sandbox.cameraQualityIndex == 0) "Camera Quality: LOW" else "Camera Quality: HIGH"
            }
        }
        container.addView(camQualityBtn)

        val camFacingBtn = Button(context).apply {
            text = "Camera Facing: REAR"
            setOnClickListener {
                sandbox.cameraFacingIndex = (sandbox.cameraFacingIndex + 1) % 2
                text = if (sandbox.cameraFacingIndex == 0) "Camera Facing: REAR" else "Camera Facing: FRONT"
            }
        }
        container.addView(camFacingBtn)

        val gfxQualityBtn = Button(context).apply {
            text = "Graphics Quality: HIGH"
            setOnClickListener {
                sandbox.graphicsQualityIndex = (sandbox.graphicsQualityIndex + 1) % 3
                val label = when (sandbox.graphicsQualityIndex) {
                    0 -> "LOW"
                    1 -> "MEDIUM"
                    else -> "HIGH"
                }
                text = "Graphics Quality: $label"
            }
        }
        container.addView(gfxQualityBtn)

        addSectionTitle("GORE, GYRO & LENS")

        val goreBtn = Button(context).apply {
            text = "Gore Intensity: ${sandbox.goreLevel.label}"
            setOnClickListener {
                val levels = PhysicsSandboxEngine.GoreLevel.entries
                sandbox.goreLevel = levels[(sandbox.goreLevel.ordinal + 1) % levels.size]
                text = "Gore Intensity: ${sandbox.goreLevel.label}"
            }
        }
        container.addView(goreBtn)

        val gyroLabel = TextView(context).apply {
            text = "Gyro Sensitivity: 1.00x"
            setTextColor(Color.WHITE)
            setPadding(0, 8, 0, 2)
        }
        container.addView(gyroLabel)

        container.addView(SeekBar(context).apply {
            max = 250
            progress = 100
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    val sens = (value / 100f).coerceAtLeast(0.2f)
                    sandbox.gyroSensitivity = sens
                    gyroLabel.text = String.format(Locale.US, "Gyro Sensitivity: %.2fx", sens)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        })

        val lensLabel = TextView(context).apply {
            text = "Lens IPD: 64mm | FOV: 92°"
            setTextColor(Color.WHITE)
            setPadding(0, 8, 0, 2)
        }
        container.addView(lensLabel)

        container.addView(SeekBar(context).apply {
            max = 40
            progress = 20
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    val ipdMm = 54 + value
                    sandbox.lensIpdMeters = ipdMm / 1000f
                    sandbox.lensFovDegrees = (82 + (value * 0.5f)).coerceIn(75f, 110f)
                    lensLabel.text = String.format(
                        Locale.US,
                        "Lens IPD: %dmm | FOV: %.0f°",
                        ipdMm,
                        sandbox.lensFovDegrees
                    )
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        })

        addSectionTitle("WEAPONS & DUMMY")

        for (wType in PhysicsSandboxEngine.WeaponType.entries) {
            container.addView(Button(context).apply {
                text = "Spawn ${wType.displayName} (${wType.damage.toInt()} DMG)"
                setOnClickListener {
                    selectedWeapon = wType
                    sandbox.spawnWeapon(wType)
                }
            })
        }

        container.addView(Button(context).apply {
            text = "Clear All Weapons"
            setTextColor(Color.rgb(255, 140, 140))
            setOnClickListener {
                sandbox.clearWeapons()
            }
        })

        container.addView(Button(context).apply {
            text = "Respawn Dummy Now"
            setOnClickListener {
                sandbox.respawnDummy()
                refreshHud()
            }
        })

        scroll.addView(container)
        return scroll
    }

    private fun refreshHud() {
        val vocalText = sandbox.lastVocalReaction?.name ?: "NONE"
        hudStatusText.text = String.format(
            Locale.US,
            "Dummy HP: %.0f/%.0f | Hits: %d | Gore: %s | Vocal: %s",
            sandbox.dummyHealth,
            sandbox.maxDummyHealth,
            sandbox.totalHitsLanded,
            sandbox.goreLevel.label,
            vocalText
        )

        if (sandbox.isDummyDown) {
            respawnBannerText.visibility = View.VISIBLE
            respawnBannerText.text = String.format(
                Locale.US,
                "DUMMY DOWN • RESPAWNING IN %.1fs",
                sandbox.respawnTimer
            )
        } else {
            respawnBannerText.visibility = View.GONE
        }
    }

    override fun onResume() {
        super.onResume()
        glSurfaceView.onResume()
        gyroSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        uiHandler.post(hudUpdater)
    }

    override fun onPause() {
        super.onPause()
        uiHandler.removeCallbacks(hudUpdater)
        sensorManager.unregisterListener(this)
        glSurfaceView.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        uiHandler.removeCallbacksAndMessages(null)
        audio.release()
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_GYROSCOPE) return
        if (lastGyroTimestampNs != 0L && !renderer.isStartupActive) {
            val dt = (event.timestamp - lastGyroTimestampNs) / 1_000_000_000f
            val sens = sandbox.gyroSensitivity
            renderer.yawDeg -= Math.toDegrees((event.values[1] * dt * sens).toDouble()).toFloat()
            renderer.pitchDeg = (
                renderer.pitchDeg + Math.toDegrees((event.values[0] * dt * sens).toDouble()).toFloat()
            ).coerceIn(-80f, 80f)
            renderer.rollDeg = (
                renderer.rollDeg + Math.toDegrees((event.values[2] * dt * sens).toDouble()).toFloat()
            ).coerceIn(-45f, 45f)
        }
        lastGyroTimestampNs = event.timestamp
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
