package com.vrsandbox.app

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
            set
