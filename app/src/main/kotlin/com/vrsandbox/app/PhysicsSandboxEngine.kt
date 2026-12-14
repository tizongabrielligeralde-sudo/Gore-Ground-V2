package com.vrsandbox.app

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class PhysicsSandboxEngine(
    private val audio: StartupAudio = StartupAudio()
) {

    enum class WeaponType(val displayName: String) {
        BLADE("BLADE"),
        HAMMER("HAMMER"),
        SPEAR("SPEAR")
    }

    enum class GoreLevel(val label: String) {
        LOW("LOW"),
        MEDIUM("MEDIUM"),
        HIGH("HIGH")
    }

    @Volatile
    var joystickX: Float = 0f

    @Volatile
    var joystickY: Float = 0f

    @Volatile
    var gyroSensitivity: Float = 1.0f

    @Volatile
    var graphicsQualityIndex: Int = 2

    @Volatile
    var goreLevel: GoreLevel = GoreLevel.MEDIUM

    @Volatile
    var isDummyDown: Boolean = false

    @Volatile
    var npcX: Float = 0f

    @Volatile
    var npcZ: Float = -3.5f

    @Volatile
    var dummyX: Float = 0f

    @Volatile
    var dummyZ: Float = -3.5f

    @Volatile
    var npcVelX: Float = 0f

    @Volatile
    var npcVelZ: Float = 0f

    @Volatile
    var dummyVelX: Float = 0f

    @Volatile
    var dummyVelZ: Float = 0f

    @Volatile
    var equippedWeapon: WeaponType = WeaponType.BLADE
        private set

    @Volatile
    var dummyHealth: Float = 100f
        private set

    private var lastReaction: StartupAudio.VocalReaction = StartupAudio.VocalReaction.IDLE

    fun spawnWeapon(weaponType: WeaponType) {
        equippedWeapon = weaponType
    }

    fun performStrike(yawDeg: Float, weaponType: WeaponType = equippedWeapon) {
        equippedWeapon = weaponType
        val rad = Math.toRadians(yawDeg.toDouble())
        val dirX = -sin(rad).toFloat()
        val dirZ = -cos(rad).toFloat()

        val baseDamage = when (weaponType) {
            WeaponType.BLADE -> 28f
            WeaponType.HAMMER -> 42f
            WeaponType.SPEAR -> 24f
        }
        val goreMultiplier = when (goreLevel) {
            GoreLevel.LOW -> 0.85f
            GoreLevel.MEDIUM -> 1.0f
            GoreLevel.HIGH -> 1.25f
        }
        val isHeavy = weaponType == WeaponType.HAMMER || goreLevel == GoreLevel.HIGH
        val impulse = (baseDamage * goreMultiplier * 0.04f).coerceIn(0.4f, 2.2f)

        val norm = sqrt((dirX * dirX + dirZ * dirZ).toDouble()).toFloat().coerceAtLeast(0.001f)
        npcVelX += (dirX / norm) * impulse
        npcVelZ += (dirZ / norm) * impulse
        dummyVelX = npcVelX
        dummyVelZ = npcVelZ

        npcX += npcVelX * 0.08f
        npcZ += npcVelZ * 0.08f
        dummyX = npcX
        dummyZ = npcZ

        dummyHealth = (dummyHealth - baseDamage * goreMultiplier).coerceAtLeast(0f)
        if (dummyHealth <= 0f) {
            isDummyDown = true
            lastReaction = StartupAudio.VocalReaction.DOWN
            audio.playImpact(1.0f, heavy = true)
            audio.playVocalReaction(StartupAudio.VocalReaction.DOWN, 1.0f)
        } else {
            val reaction = if (isHeavy) {
                StartupAudio.VocalReaction.GRUNT
            } else {
                StartupAudio.VocalReaction.HURT
            }
            lastReaction = reaction
            audio.playImpact((baseDamage / 42f).coerceIn(0.2f, 1.0f), heavy = isHeavy)
            audio.playVocalReaction(reaction, (baseDamage / 42f).coerceIn(0.2f, 1.0f))
        }
    }

    fun step(dt: Float) {
        val damping = (1f - 3.5f * dt).coerceIn(0f, 1f)
        npcVelX *= damping
        npcVelZ *= damping
        dummyVelX = npcVelX
        dummyVelZ = npcVelZ

        npcX += npcVelX * dt
        npcZ += npcVelZ * dt
        dummyX = npcX
        dummyZ = npcZ
    }

    fun resetDummy() {
        dummyHealth = 100f
        isDummyDown = false
        npcX = 0f
        npcZ = -3.5f
        dummyX = 0f
        dummyZ = -3.5f
        npcVelX = 0f
        npcVelZ = 0f
        dummyVelX = 0f
        dummyVelZ = 0f
        lastReaction = StartupAudio.VocalReaction.IDLE
    }
}
