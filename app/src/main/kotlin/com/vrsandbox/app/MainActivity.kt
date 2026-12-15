package com.vrsandbox.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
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

class MainActivity : ComponentActivity() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val startupAudio = StartupAudio()
    private val sandbox = PhysicsSandboxEngine(startupAudio)

    private lateinit var glSurfaceView: GLSurfaceView
    private lateinit var renderer: VRRenderer
    private lateinit var splashOverlay: FrameLayout
    private lateinit var menuOverlay: LinearLayout
    private lateinit var hudOverlay: LinearLayout

    private var currentNpcMeshBuffers: Any? = null
    private var currentHandMeshBuffers: Any? = null
    private var currentWeaponMeshBuffers: Any? = null
    private var currentWeaponTableMeshBuffers: Any? = null

    private var handTracker: MediaPipeHandTracker? = null
    private var handOverlayView: PolygonHandOverlayView? = null

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            initializeOptionalModules()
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
            if (handOverlayView == null) {
                handOverlayView = PolygonHandOverlayView(this)
            }
            if (handTracker == null) {
                handTracker = MediaPipeHandTracker(this) { _, _, _, _ ->
                    // Handle (x, y, z, isPinching) hand-tracking updates here
                }
            }
        } catch (_: Throwable) {
            // Keep core VR sandbox running even if an optional module fails at runtime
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
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP or Gravity.START
            visibility = View.GONE
            setPadding(24, 24, 24, 24)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )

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

            addView(strikeButton)
            addView(weaponButton)
            addView(resetButton)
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
    }

    override fun onPause() {
        glSurfaceView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(splashTransitionRunnable)
        super.onDestroy()
    }
}
