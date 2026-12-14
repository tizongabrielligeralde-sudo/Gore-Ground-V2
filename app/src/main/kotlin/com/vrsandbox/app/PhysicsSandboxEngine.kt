package com.vrsandbox.app

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class PhysicsSandboxEngine(private val audio: StartupAudio? = null) {

    enum class WeaponType(val displayName: String, val damage: Float, val heavyHit: Boolean) {
        BLADE("Combat Blade", 42f, true),
        BAT("Heavy Baton", 28f, true),
        KNIFE("Tactical Knife", 22f, false)
    }

    enum class GoreLevel(val label: String, val multiplier: Float) {
        OFF("Off", 0f),
        LOW("Low", 0.5f),
        MEDIUM("Medium", 1.0f),
        HIGH("High", 2.0f)
    }

    data class SpawnedWeapon(
        val id: Int,
        val type: WeaponType,
        val x: Float,
        val y: Float,
        val z: Float,
        val swingProgress: Float = 0f
    )

    data class GoreParticle(
        val x: Float,
        val y: Float,
        val z: Float,
        val vx: Float,
        val vy: Float,
        val vz: Float,
        val life: Float,
        val maxLife: Float
    )

    // Player & Locomotion state
    var playerX: Float = 0f
        private set
    var playerY: Float = 0f
        private set
    var playerZ: Float = -3.5f
        private set

    var joystickX: Float = 0f
    var joystickY: Float = 0f
    var moveSpeed: Float = 4.2f

    // Settings state
    var goreLevel: GoreLevel = GoreLevel.HIGH
    var gyroSensitivity: Float = 1.0f
    var lensIpdMeters: Float = 0.064f
    var lensFovDegrees: Float = 92f
    var cameraQualityIndex: Int = 1 // 0 = Low, 1 = High
    var cameraFacingIndex: Int = 0 // 0 = Rear, 1 = Front
    var graphicsQualityIndex: Int = 2 // 0 = Low, 1 = Medium, 2 = High

    // NPC Dummy & 3-second respawn state
    val dummyBaseX: Float = 0f
    val dummyBaseY: Float = 0f
    val dummyBaseZ: Float = 2.5f

    var dummyHealth: Float = 100f
        private set
    val maxDummyHealth: Float = 100f
    var isDummyDown: Boolean = false
        private set
    var isLimbDetached: Boolean = false
        private set
    var ragdollTiltAngle: Float = 0f
        private set
    var respawnTimer: Float = 0f
        private set
    val respawnDuration: Float = 3.0f

    var lastVocalReaction: StartupAudio.VocalReaction? = null
        private set
    var totalHitsLanded: Int = 0
        private set

    private var nextWeaponId
