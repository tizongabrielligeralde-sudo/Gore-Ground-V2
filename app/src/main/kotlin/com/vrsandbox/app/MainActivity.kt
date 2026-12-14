package com.vrsandbox.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlin.math.abs

class MainActivity : AppCompatActivity(), SensorEventListener {

    private lateinit var glSurfaceView: GLSurfaceView
    private lateinit var sensorManager: SensorManager
    private var gyroSensor: Sensor? = null

    private val audio = StartupAudio()
    private val sandbox = PhysicsSandboxEngine(audio)
    private val renderer = VRRenderer(sandbox, this)

    private lateinit var startupOverlay: FrameLayout
    private lateinit var hudStatusText: TextView
    private lateinit var respawnBannerText: TextView
    private lateinit var menuScrollView: ScrollView
    private lateinit var actionPromptBanner: LinearLayout
    private lateinit var actionPromptText: TextView
    private lateinit var handPolygonView: PolygonHandOverlayView
    private lateinit var cameraPreviewView: TextureView

    private val uiHandler = Handler(Looper.getMainLooper())
    private var mediaPipeHandTracker: MediaPipeHandTracker? = null
    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var cameraManager: CameraManager? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null

    private var lastGyroTimestampNs: Long = 0L
    private var lastNpcTickMs: Long = 0L
    private var npcElapsedSec: Float = 0f
    private var playerWorldX: Float = 0f
    private var playerWorldZ: Float = 0f
    private var npcWorldX: Float = 0f
    private var npcWorldZ: Float = -3.5f
    private var npcMoveEnabled: Boolean = true
    private var selectedWeapon: PhysicsSandboxEngine.WeaponType = PhysicsSandboxEngine.WeaponType.BLADE
    private var connectedControllerName: String = "NONE"

    private val spawnTableX = 0f
    private val spawnTableZ = -1.85f

    @Volatile
    private var handNormX: Float = 0.5f

    @Volatile
    private var handNormY: Float = 0.5f

    @Volatile
    private var handOpenness: Float = 0.5f

    @Volatile
    private var isHandDetected: Boolean = false

    private var cameraFacingIndex: Int = 1 // 1 = Front camera by default for hand tracking
    private var cameraQualityIndex: Int = 0 // 0 = 320x240 for fast MediaPipe frames

    @Volatile
    var currentNpcMeshBuffers: PolygonAnatomyMesh.MeshBuffers =
        PolygonAnatomyMesh.buildBuffers(PolygonAnatomyMesh.humanoidParts())
        internal set

    @Volatile
    var currentHandMeshBuffers: PolygonAnatomyMesh.MeshBuffers =
        PolygonAnatomyMesh.buildBuffers(PolygonAnatomyMesh.handParts())
        internal set

    @Volatile
    var currentWeaponMeshBuffers: WeaponPolygonMesh.MeshBuffers =
        WeaponPolygonMesh.buildBuffers(WeaponPolygonMesh.weaponParts(selectedWeapon.name))
        internal set

    @Volatile
    var currentWeaponTableMeshBuffers: WeaponTableMesh.MeshBuffers =
        WeaponTableMesh.buildBuffers(WeaponTableMesh.tableParts(spawnTableX, 0f, spawnTableZ))
        internal set

    private val requestCameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startCameraTrackingIfAllowed()
            } else {
                isHandDetected = false
                refreshHud()
            }
        }

    private val hudUpdater = object : Runnable {
        override fun run() {
            detectConnectedController()
            stepPlayerAndNpc()
            rebuildMeshes()
            updateHandIndicatorUi()
            updateActionPromptIndicator()
            refreshHud()
            uiHandler.postDelayed(this, 100L)
        }
    }

    private val handFrameAnalyzer = object : Runnable {
        override fun run() {
            val tracker = mediaPipeHandTracker
            if (tracker != null && tracker.isReady() &&
                ::cameraPreviewView.isInitialized && cameraPreviewView.isAvailable && cameraDevice != null
            ) {
                val bitmap = cameraPreviewView.getBitmap(256, 192)
                if (bitmap != null) {
                    tracker.detectAsync(bitmap)
                    bitmap.recycle()
                }
            }
            uiHandler.postDelayed(this, 65L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ControllerKeybindManager.load(this)

        mediaPipeHandTracker = MediaPipeHandTracker(this) { rawX, rawY, openness, detected ->
            if (!detected) {
                isHandDetected = false
                return@MediaPipeHandTracker
            }
            val targetX = if (cameraFacingIndex == 1) 1f - rawX else rawX
            val targetY = rawY
            val alpha = 0.45f
            handNormX = if (isHandDetected) handNormX + (targetX - handNormX) * alpha else targetX
            handNormY = if (isHandDetected) handNormY + (targetY - handNormY) * alpha else targetY
            handOpenness = openness
            isHandDetected = true
        }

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

        // Polygon hand overlay driven by MediaPipe landmarks
        handPolygonView = PolygonHandOverlayView(this).apply {
            visibility = View.GONE
        }
        rootLayout.addView(handPolygonView, FrameLayout.LayoutParams(130, 130))

        // Corner camera preview for MediaPipe hand input
        cameraPreviewView = TextureView(this).apply {
            alpha = 0.7f
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                    if (hasCameraPermission()) {
                        openCameraPreview()
                    }
                }
                override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
                override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                    closeCameraPreview()
                    return true
                }
                override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
            }
        }
        rootLayout.addView(
            cameraPreviewView,
            FrameLayout.LayoutParams(180, 120).apply {
                gravity = Gravity.TOP or Gravity.START
                setMargins(20, 80, 20, 20)
            }
        )

        // 2. Non-Clickable Physical Controller Action Prompt Indicator (Bottom-Center)
        actionPromptBanner = createActionPromptIndicator()
        rootLayout.addView(
            actionPromptBanner,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                bottomMargin = 28
            }
        )

        // 3. Top-Center Status & Respawn Indicator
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

        // 4. Right-Side Menu Toggle & Settings Drawer
        val menuToggleBtn = Button(this).apply {
            text = "MENU"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(42, 68, 118))
            setOnClickListener {
                menuScrollView.visibility =
                    if (menuScrollView.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        }
        rootLayout.addView(
            menuToggleBtn,
            FrameLayout.LayoutParams(190, 84).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                setMargins(24, 24, 24, 24)
            }
        )

        menuScrollView = createSettingsMenu()
        menuScrollView.visibility = View.GONE
        rootLayout.addView(
            menuScrollView,
            FrameLayout.LayoutParams(450, FrameLayout.LayoutParams.MATCH_PARENT).apply {
                gravity = Gravity.TOP or Gravity.END
                setMargins(16, 16, 224, 16)
            }
        )

        // 5. Startup Splash Overlay
        startupOverlay = createStartupOverlay {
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

        cameraManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        gyroSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

        detectConnectedController()
        lastNpcTickMs = SystemClock.uptimeMillis()
        rebuildMeshes()
        renderer.isStartupActive = true
        audio.playStartupChime()
        uiHandler.postDelayed({ dismissStartupOverlay() }, 1800L)
        uiHandler.post(hudUpdater)
        uiHandler.post(handFrameAnalyzer)
    }

    private fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun startCameraTrackingIfAllowed() {
        if (hasCameraPermission()) {
            ensureCameraThread()
            if (cameraPreviewView.isAvailable) {
                openCameraPreview()
            }
        } else {
            requestCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun ensureCameraThread() {
        if (cameraThread == null) {
            val thread = HandlerThread("MediaPipeVrCameraThread").apply { start() }
            cameraThread = thread
            cameraHandler = Handler(thread.looper)
        }
    }

    private fun findCameraIdForFacing(): String? {
        val manager = cameraManager ?: return null
        val desiredLens = if (cameraFacingIndex == 1) {
            CameraCharacteristics.LENS_FACING_FRONT
        } else {
            CameraCharacteristics.LENS_FACING_BACK
        }
        for (id in manager.cameraIdList) {
            val chars = manager.getCameraCharacteristics(id)
            if (chars.get(CameraCharacteristics.LENS_FACING) == desiredLens) {
                return id
            }
        }
        return manager.cameraIdList.firstOrNull()
    }

    private fun openCameraPreview() {
        if (!hasCameraPermission() || cameraDevice != null) return
        val texture = cameraPreviewView.surfaceTexture ?: return
        val cameraId = findCameraIdForFacing() ?: return
        val manager = cameraManager ?: return

        ensureCameraThread()
        val width = if (cameraQualityIndex == 0) 320 else 640
        val height = if (cameraQualityIndex == 0) 240 else 480
        texture.setDefaultBufferSize(width, height)

        try {
            manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    cameraDevice = device
                    createPreviewSession(device, Surface(texture))
                }

                override fun onDisconnected(device: CameraDevice) {
                    device.close()
                    cameraDevice = null
                }

                override fun onError(device: CameraDevice, error: Int) {
                    device.close()
                    cameraDevice = null
                }
            }, cameraHandler)
        } catch (_: SecurityException) {
            isHandDetected = false
        }
    }

    private fun createPreviewSession(device: CameraDevice, surface: Surface) {
        try {
            device.createCaptureSession(
                listOf(surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        captureSession = session
                        try {
                            val reqBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                addTarget(surface)
                                set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                            }
                            session.setRepeatingRequest(reqBuilder.build(), null, cameraHandler)
                        } catch (_: Exception) {
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        isHandDetected = false
                    }
                },
                cameraHandler
            )
        } catch (_: Exception) {
            isHandDetected = false
        }
    }

    private fun closeCameraPreview() {
        try {
            captureSession?.close()
        } catch (_: Exception) {
        }
        captureSession = null

        try {
            cameraDevice?.close()
        } catch (_: Exception) {
        }
        cameraDevice = null
        isHandDetected = false
    }

    private fun updateHandIndicatorUi() {
        if (!::handPolygonView.isInitialized) return
        if (!isHandDetected || renderer.isStartupActive) {
            handPolygonView.visibility = View.GONE
            return
        }
        val rootWidth = (glSurfaceView.width - handPolygonView.width).coerceAtLeast(1)
        val rootHeight = (glSurfaceView.height - handPolygonView.height).coerceAtLeast(1)
        handPolygonView.visibility = View.VISIBLE
        handPolygonView.translationX = handNormX * rootWidth
        handPolygonView.translationY = handNormY * rootHeight
        handPolygonView.invalidate()
    }

    private fun detectConnectedController() {
        val ids = InputDevice.getDeviceIds()
        for (id in ids) {
            val dev = InputDevice.getDevice(id) ?: continue
            val sources = dev.sources
            if ((sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
            ) {
                connectedControllerName = dev.name.take(18)
                return
            }
        }
        connectedControllerName = "NONE"
    }

    private fun applyDeadzone(raw: Float, deadzone: Float = 0.18f): Float {
        return if (abs(raw) < deadzone) 0f else raw.coerceIn(-1f, 1f)
    }

    override fun onGenericMotionEvent(event: MotionEvent?): Boolean {
        if (event == null || renderer.isStartupActive) return super.onGenericMotionEvent(event)
        val isController = (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK ||
            (event.source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
        if (!isController) return super.onGenericMotionEvent(event)

        // Left Joystick (AXIS_X / AXIS_Y) primary, D-Pad hat fallback
        val leftStickX = applyDeadzone(event.getAxisValue(MotionEvent.AXIS_X))
        val leftStickY = applyDeadzone(event.getAxisValue(MotionEvent.AXIS_Y))
        val hatX = applyDeadzone(event.getAxisValue(MotionEvent.AXIS_HAT_X), 0.1f)
        val hatY = applyDeadzone(event.getAxisValue(MotionEvent.AXIS_HAT_Y), 0.1f)

        val moveX = if (abs(leftStickX) > 0f) leftStickX else hatX
        val moveY = if (abs(leftStickY) > 0f) -leftStickY else -hatY

        sandbox.joystickX = moveX
        sandbox.joystickY = moveY
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (event != null && event.repeatCount > 0) return true
        val action = ControllerKeybindManager.actionForKeyCode(keyCode)
        if (action != null && !renderer.isStartupActive) {
            when (action) {
                ControllerKeybindManager.GameAction.STRIKE -> {
                    triggerSafeStrike()
                    refreshHud()
                }
                ControllerKeybindManager.GameAction.GRAB_WEAPON -> {
                    grabNearestTableWeapon()
                }
                ControllerKeybindManager.GameAction.RECENTER_GYRO -> {
                    recenterGyroOrientation()
                }
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun nextWeaponType(): PhysicsSandboxEngine.WeaponType {
        val weapons = PhysicsSandboxEngine.WeaponType.entries
        val nextIndex = (weapons.indexOf(selectedWeapon) + 1) % weapons.size
        return weapons[nextIndex]
    }

    private fun grabNearestTableWeapon() {
        if (!isNearSpawnTable()) return
        equipWeaponFromTable(nextWeaponType())
    }

    private fun createActionPromptIndicator(): LinearLayout {
        val banner = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.argb(205, 18, 22, 32))
            setPadding(22, 12, 22, 12)
            isClickable = false
            isFocusable = false
        }

        actionPromptText = TextView(this@MainActivity).apply {
            textSize = 13f
            setTextColor(Color.rgb(245, 220, 150))
            isClickable = false
            isFocusable = false
        }

        banner.addView(actionPromptText)
        return banner
    }

    private fun updateActionPromptIndicator() {
        if (!::actionPromptBanner.isInitialized || !::actionPromptText.isInitialized) return
        if (renderer.isStartupActive) {
            actionPromptBanner.visibility = View.GONE
            return
        }

        val strikeBtn = ControllerKeybindManager.keyName(
            ControllerKeybindManager.getKeyCode(ControllerKeybindManager.GameAction.STRIKE)
        )
        val grabBtn = ControllerKeybindManager.keyName(
            ControllerKeybindManager.getKeyCode(ControllerKeybindManager.GameAction.GRAB_WEAPON)
        )

        actionPromptBanner.visibility = View.VISIBLE
        if (isNearSpawnTable()) {
            val nextWeapon = nextWeaponType().displayName
            actionPromptText.setTextColor(Color.rgb(255, 215, 120))
            actionPromptText.text =
                "[L-Stick] Move  •  [$grabBtn] ${ControllerKeybindManager.GameAction.GRAB_WEAPON.label} ($nextWeapon)  •  [$strikeBtn] ${ControllerKeybindManager.GameAction.STRIKE.label}"
        } else {
            actionPromptText.setTextColor(Color.rgb(200, 220, 245))
            actionPromptText.text =
                "[L-Stick] Move  •  [$strikeBtn] ${ControllerKeybindManager.GameAction.STRIKE.label}"
        }
    }

    private fun equipWeaponFromTable(wType: PhysicsSandboxEngine.WeaponType) {
        selectedWeapon = wType
        rebuildMeshes()
        try {
            sandbox.spawnWeapon(wType)
        } catch (_: Exception) {
        }
        updateActionPromptIndicator()
        refreshHud()
    }

    private fun isNearSpawnTable(): Boolean {
        val dx = playerWorldX - spawnTableX
        val dz = playerWorldZ - spawnTableZ
        return kotlin.math.hypot(dx.toDouble(), dz.toDouble()) <= 3.2
    }

    private fun triggerSafeStrike() {
        try {
            sandbox.performStrike(renderer.yawDeg, selectedWeapon)
        } catch (_: Exception) {
        }
    }

    private fun stepPlayerAndNpc() {
        val nowMs = SystemClock.uptimeMillis()
        val dt = ((nowMs - lastNpcTickMs) / 1000f).coerceIn(0f, 0.25f)
        lastNpcTickMs = nowMs

        if (!renderer.isStartupActive) {
            val moveSpeed = 2.8f
            playerWorldX += sandbox.joystickX * moveSpeed * dt
            playerWorldZ -= sandbox.joystickY * moveSpeed * dt
        }

        readFloatFieldIfPresent(sandbox, "npcX")?.let { npcWorldX = it }
        readFloatFieldIfPresent(sandbox, "dummyX")?.let { npcWorldX = it }
        readFloatFieldIfPresent(sandbox, "npcZ")?.let { npcWorldZ = it }
        readFloatFieldIfPresent(sandbox, "dummyZ")?.let { npcWorldZ = it }

        if (!npcMoveEnabled || renderer.isStartupActive || sandbox.isDummyDown) return

        npcElapsedSec += dt
        val patrolVx = kotlin.math.cos(npcElapsedSec * 1.15f) * 1.4f
        val patrolVz = kotlin.math.sin(npcElapsedSec * 0.85f) * 1.4f

        npcWorldX += patrolVx * dt
        npcWorldZ += patrolVz * dt

        trySetFloatField(sandbox, "npcVelX", patrolVx)
        trySetFloatField(sandbox, "npcVelZ", patrolVz)
        trySetFloatField(sandbox, "dummyVelX", patrolVx)
        trySetFloatField(sandbox, "dummyVelZ", patrolVz)

        trySetFloatField(sandbox, "npcX", npcWorldX)
        trySetFloatField(sandbox, "npcZ", npcWorldZ)
        trySetFloatField(sandbox, "dummyX", npcWorldX)
        trySetFloatField(sandbox, "dummyZ", npcWorldZ)
    }

    private fun rebuildMeshes() {
        val walkPhase = if (npcMoveEnabled && !sandbox.isDummyDown) npcElapsedSec * 6.5f else 0f
        currentNpcMeshBuffers = PolygonAnatomyMesh.buildBuffers(
            PolygonAnatomyMesh.humanoidParts(
                x = npcWorldX,
                y = 0f,
                z = npcWorldZ,
                walkPhase = walkPhase,
                isDown = sandbox.isDummyDown
            )
        )

        val handX = (handNormX - 0.5f) * 1.4f
        val handY = (0.5f - handNormY) * 1.0f - 0.15f
        currentHandMeshBuffers = PolygonAnatomyMesh.buildBuffers(
            PolygonAnatomyMesh.handParts(
                x = handX,
                y = handY,
                z = -1.2f,
                openAmount = if (isHandDetected) handOpenness else 0.35f
            )
        )

        currentWeaponMeshBuffers = WeaponPolygonMesh.buildBuffers(
            WeaponPolygonMesh.weaponParts(
                weaponName = selectedWeapon.name,
                x = 0.25f,
                y = -0.22f,
                z = -0.95f
            )
        )

        currentWeaponTableMeshBuffers = WeaponTableMesh.buildBuffers(
            WeaponTableMesh.tableParts(
                x = spawnTableX - playerWorldX,
                y = 0f,
                z = spawnTableZ - playerWorldZ
            )
        )
    }

    private fun readFloatFieldIfPresent(target: Any, fieldName: String): Float? {
        return try {
            val field = target.javaClass.getDeclaredField(fieldName)
            field.isAccessible = true
            if (field.type == Float::class.javaPrimitiveType || field.type == Float::class.javaObjectType) {
                field.getFloat(target)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun trySetFloatField(target: Any, fieldName: String, value: Float) {
        try {
            val field = target.javaClass.getDeclaredField(fieldName)
            field.isAccessible = true
            if (field.type == Float::class.javaPrimitiveType || field.type == Float::class.javaObjectType) {
                field.setFloat(target, value)
            }
        } catch (_: Exception) {
        }
    }

    private fun recenterGyroOrientation() {
        renderer.yawDeg = 0f
        renderer.pitchDeg = 0f
        renderer.rollDeg = 0f
        lastGyroTimestampNs = 0L
        refreshHud()
    }

    private fun dismissStartupOverlay() {
        if (!renderer.isStartupActive) return
        renderer.isStartupActive = false
        startupOverlay.visibility = View.GONE
        lastGyroTimestampNs = 0L
        lastNpcTickMs = SystemClock.uptimeMillis()
        startCameraTrackingIfAllowed()
        updateActionPromptIndicator()
        refreshHud()
    }

    private fun createStartupOverlay(onEnter: () -> Unit): FrameLayout {
        return FrameLayout(this@MainActivity).apply {
            setBackgroundColor(Color.rgb(8, 10, 18))
            isClickable = true
            setOnClickListener { onEnter() }

            val box = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(32, 32, 32, 32)
            }

            val titleView = TextView(this@MainActivity).apply {
                text = "VR SANDBOX"
                textSize = 26f
                setTextColor(Color.rgb(138, 180, 248))
                gravity = Gravity.CENTER
            }
            box.addView(titleView)

            val subtitleView = TextView(this@MainActivity).apply {
                text = "Tap to enter Arena"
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

    private fun createSettingsMenu(): ScrollView {
        val scroll = ScrollView(this@MainActivity).apply {
            setBackgroundColor(Color.argb(225, 16, 20, 30))
            setPadding(20, 20, 20, 20)
        }

        val container = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
        }

        fun addSectionTitle(titleText: String) {
            container.addView(TextView(this@MainActivity).apply {
                text = titleText
                textSize = 15f
                setTextColor(Color.rgb(138, 180, 248))
                setPadding(0, 12, 0, 6)
            })
        }

        addSectionTitle("CONTROLLER KEYBINDS (JOY-CON / PS4 / PS5)")

        for (action in ControllerKeybindManager.GameAction.entries) {
            val initialCode = ControllerKeybindManager.getKeyCode(action)
            container.addView(Button(this@MainActivity).apply {
                text = "${action.label}: ${ControllerKeybindManager.keyName(initialCode)}"
                setOnClickListener {
                    val updatedCode = ControllerKeybindManager.cycleKeyCode(this@MainActivity, action)
                    text = "${action.label}: ${ControllerKeybindManager.keyName(updatedCode)}"
                    updateActionPromptIndicator()
                    refreshHud()
                }
            })
        }

        addSectionTitle("MEDIAPIPE CAMERA & GRAPHICS")

        val camFacingBtn = Button(this@MainActivity).apply {
            text = if (cameraFacingIndex == 1) "Camera Facing: FRONT" else "Camera Facing: REAR"
            setOnClickListener {
                cameraFacingIndex = (cameraFacingIndex + 1) % 2
                text = if (cameraFacingIndex == 1) "Camera Facing: FRONT" else "Camera Facing: REAR"
                if (hasCameraPermission() && cameraDevice != null) {
                    closeCameraPreview()
                    openCameraPreview()
                }
            }
        }
        container.addView(camFacingBtn)

        val gfxQualityBtn = Button(this@MainActivity).apply {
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

        addSectionTitle("NPC, GORE, GYRO & LENS")

        container.addView(Button(this@MainActivity).apply {
            text = if (npcMoveEnabled) "NPC Patrol: ON" else "NPC Patrol: OFF"
            setOnClickListener {
                npcMoveEnabled = !npcMoveEnabled
                text = if (npcMoveEnabled) "NPC Patrol: ON" else "NPC Patrol: OFF"
            }
        })

        val goreBtn = Button(this@MainActivity).apply {
            text = "Gore Intensity: ${sandbox.goreLevel.label}"
            setOnClickListener {
                val levels = PhysicsSandboxEngine.GoreLevel.entries
                sandbox.goreLevel = levels[(sandbox.goreLevel.ordinal + 1) % levels.size]
                text = "Gore Intensity: ${sandbox.goreLevel.label}"
            }
        }
        container.addView(goreBtn)

        container.addView(Button(this@MainActivity).apply {
            text = "Recenter Gyro Head Tracking"
            setOnClickListener {
                recenterGyroOrientation()
            }
        })

        val gyroLabel = TextView(this@MainActivity).apply {
            text = "Gyro Sensitivity: 1.00x"
            setTextColor(Color.WHITE)
            setPadding(0, 8, 0, 2)
        }
        container.addView(gyroLabel)

        container.addView(SeekBar(this@MainActivity).apply {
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

        val lensLabel = TextView(this@MainActivity).apply {
            text = "Lens IPD: 64mm | FOV: 92°"
            setTextColor(Color.WHITE)
            setPadding(0, 8, 0, 2)
        }
        container.addView(lensLabel)

        container.addView(SeekBar(this@MainActivity).apply {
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

        container.addView(Button(this@MainActivity).apply {
            text = "Clear Equipped / Dropped Weapons"
            setTextColor(Color.rgb(255, 140, 140))
            setOnClickListener {
                sandbox.clearWeapons()
            }
        })

        container.addView(Button(this@MainActivity).apply {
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
        val mpStatus = when {
            mediaPipeHandTracker?.isReady() != true -> "NO_MODEL"
            isHandDetected -> String.format(Locale.US, "%.2f,%.2f", handNormX, handNormY)
            else -> "READY"
        }
        val npcState = if (npcMoveEnabled && !sandbox.isDummyDown) "PATROL" else "IDLE"
        val tableState = if (isNearSpawnTable()) "NEAR" else "AWAY"
        val strikeKey = ControllerKeybindManager.keyName(
            ControllerKeybindManager.getKeyCode(ControllerKeybindManager.GameAction.STRIKE)
        )
        hudStatusText.text = String.format(
            Locale.US,
            "HP: %.0f/%.0f | Hits: %d | NPC: %s | Table: %s | Wpn: %s | Pad: %s [%s] | MP: %s | Gyro: %.0f°/%.0f° | Vocal: %s",
            sandbox.dummyHealth,
            sandbox.maxDummyHealth,
            sandbox.totalHitsLanded,
            npcState,
            tableState,
            selectedWeapon.displayName,
            connectedControllerName,
            strikeKey,
            mpStatus,
            renderer.yawDeg,
            renderer.pitchDeg,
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
        lastGyroTimestampNs = 0L
        lastNpcTickMs = SystemClock.uptimeMillis()
        glSurfaceView.onResume()
        gyroSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        if (!renderer.isStartupActive) {
            startCameraTrackingIfAllowed()
        }
        uiHandler.post(hudUpdater)
        uiHandler.post(handFrameAnalyzer)
    }

    override fun onPause() {
        super.onPause()
        uiHandler.removeCallbacks(hudUpdater)
        uiHandler.removeCallbacks(handFrameAnalyzer)
        closeCameraPreview()
        sensorManager.unregisterListener(this)
        glSurfaceView.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        uiHandler.removeCallbacksAndMessages(null)
        closeCameraPreview()
        cameraThread?.quitSafely()
        cameraThread = null
        cameraHandler = null
        mediaPipeHandTracker?.close()
        mediaPipeHandTracker = null
        audio.release()
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_GYROSCOPE) return
        if (lastGyroTimestampNs != 0L && !renderer.isStartupActive) {
            val dt = ((event.timestamp - lastGyroTimestampNs) / 1_000_000_000f).coerceIn(0f, 0.25f)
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
