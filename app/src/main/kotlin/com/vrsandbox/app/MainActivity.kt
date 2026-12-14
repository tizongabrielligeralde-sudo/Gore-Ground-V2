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
    private val renderer = VRRenderer(sandbox)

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

    private var cameraFacingIndex: Int = 1
    private var cameraQualityIndex: Int = 0

    @Volatile
    var currentNpcMeshBuffers: Any =
        PolygonAnatomyMesh.buildBuffers(PolygonAnatomyMesh.humanoidParts())
        internal set

    @Volatile
    var currentHandMeshBuffers: Any =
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

        handPolygonView = PolygonHandOverlayView(this).apply {
            visibility = View.GONE
        }
        rootLayout.addView(handPolygonView, FrameLayout.LayoutParams(130, 130))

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
                override fun onSurfaceTextureUpdated(
