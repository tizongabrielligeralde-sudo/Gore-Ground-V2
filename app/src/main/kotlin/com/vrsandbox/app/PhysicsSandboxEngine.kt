package com.vrsandbox.app

class PhysicsSandboxEngine {
    var dummyHealth: Float = 100f
        private set
    var isDummyDown: Boolean = false
        private set
    var respawnTimer: Float = 0f
        private set
    var goreIntensity: Float = 1.0f

    fun applyImpact(damage: Float) {
        if (isDummyDown || damage <= 0f) return
        dummyHealth = (dummyHealth - damage).coerceAtLeast(0f)
        if (dummyHealth <= 0f) {
            isDummyDown = true
            respawnTimer = 3.0f
        }
    }

    fun update(deltaSeconds: Float) {
        if (!isDummyDown) return
        respawnTimer -= deltaSeconds
        if (respawnTimer <= 0f) {
            respawnTimer = 0f
            dummyHealth = 100f
            isDummyDown = false
        }
    }
}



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

    private var nextWeaponId = 1
    private val weaponsLock = Any()
    private val _spawnedWeapons = mutableListOf<SpawnedWeapon>()
    val spawnedWeapons: List<SpawnedWeapon>
        get() = synchronized(weaponsLock) { _spawnedWeapons.toList() }

    private val goreLock = Any()
    private val _goreParticles = mutableListOf<GoreParticle>()
    val goreParticles: List<GoreParticle>
        get() = synchronized(goreLock) { _goreParticles.toList() }

    fun spawnWeapon(type: WeaponType) {
        synchronized(weaponsLock) {
            val index = _spawnedWeapons.size
            val offsetX = ((index % 3) - 1) * 0.45f
            val offsetY = 1.05f + (index / 3) * 0.18f
            val offsetZ = playerZ + 1.4f
            _spawnedWeapons.add(
                SpawnedWeapon(
                    id = nextWeaponId++,
                    type = type,
                    x = playerX + offsetX,
                    y = offsetY,
                    z = offsetZ,
                    swingProgress = 0.25f
                )
            )
        }
    }

    fun clearWeapons() {
        synchronized(weaponsLock) {
            _spawnedWeapons.clear()
        }
    }

    fun performStrike(yawDegrees: Float, weaponType: WeaponType = WeaponType.BLADE) {
        val yawRad = Math.toRadians(yawDegrees.toDouble())
        val forwardX = -sin(yawRad).toFloat()
        val forwardZ = -cos(yawRad).toFloat()

        // Spawn or thrust an active weapon in front of the player
        synchronized(weaponsLock) {
            val thrustX = playerX + forwardX * 1.15f
            val thrustY = 1.15f
            val thrustZ = playerZ + forwardZ * 1.15f
            if (_spawnedWeapons.isEmpty()) {
                _spawnedWeapons.add(
                    SpawnedWeapon(
                        id = nextWeaponId++,
                        type = weaponType,
                        x = thrustX,
                        y = thrustY,
                        z = thrustZ,
                        swingProgress = 1.0f
                    )
                )
            } else {
                val lastIdx = _spawnedWeapons.lastIndex
                val current = _spawnedWeapons[lastIdx]
                _spawnedWeapons[lastIdx] = current.copy(
                    x = thrustX,
                    y = thrustY,
                    z = thrustZ,
                    swingProgress = 1.0f
                )
            }
        }

        // Check distance from player to NPC dummy
        val dx = dummyBaseX - playerX
        val dz = dummyBaseZ - playerZ
        val dist = sqrt(dx * dx + dz * dz)
        val reach = 4.6f

        if (dist <= reach) {
            applyImpact(weaponType.damage, weaponType.heavyHit)
        } else {
            audio?.playImpact(heavy = false)
        }
    }

    fun applyImpact(rawDamage: Float, heavy: Boolean = true) {
        if (rawDamage <= 0f) return
        audio?.playImpact(heavy = heavy)

        if (isDummyDown) {
            spawnGoreBurst(intensityScale = 0.6f, countOverride = 6)
            return
        }

        totalHitsLanded += 1
        dummyHealth = (dummyHealth - rawDamage).coerceAtLeast(0f)

        // Trigger vocal reactions based on damage severity and remaining health
        val reaction = when {
            dummyHealth <= 0f -> StartupAudio.VocalReaction.SCREAM
            rawDamage >= 35f || dummyHealth <= 40f -> StartupAudio.VocalReaction.CHOKE
            else -> StartupAudio.VocalReaction.GASP
        }
        lastVocalReaction = reaction
        audio?.playVocalReaction(reaction)

        // Emit gore splatter particles scaled by Gore Intensity setting
        val burstScale = if (dummyHealth <= 0f) 1.8f else 1.0f
        spawnGoreBurst(intensityScale = burstScale)

        if (dummyHealth <= 35f && goreLevel != GoreLevel.OFF) {
            isLimbDetached = true
        }

        if (dummyHealth <= 0f) {
            isDummyDown = true
            respawnTimer = respawnDuration
            ragdollTiltAngle = 78f
        }
    }

    private fun spawnGoreBurst(intensityScale: Float, countOverride: Int? = null) {
        if (goreLevel == GoreLevel.OFF) return
        val baseCount = countOverride ?: (10 * goreLevel.multiplier * intensityScale).toInt().coerceIn(4, 36)

        synchronized(goreLock) {
            for (i in 0 until baseCount) {
                val angle = (i.toFloat() / baseCount.coerceAtLeast(1)) * (2.0 * Math.PI).toFloat()
                val speed = 1.4f + (i % 5) * 0.55f * intensityScale
                _goreParticles.add(
                    GoreParticle(
                        x = dummyBaseX,
                        y = 1.25f + (i % 3) * 0.2f,
                        z = dummyBaseZ,
                        vx = cos(angle) * speed,
                        vy = 1.8f + (i % 4) * 0.65f,
                        vz = sin(angle) * speed,
                        life = 0.85f,
                        maxLife = 0.85f
                    )
                )
            }
        }
    }

    fun update(deltaSeconds: Float, yawDegrees: Float = 0f) {
        val dt = deltaSeconds.coerceIn(0f, 0.05f)

        // 1. Left Joystick Movement (relative to horizontal look direction)
        val magSq = joystickX * joystickX + joystickY * joystickY
        if (magSq > 0.0025f) {
            val mag = sqrt(magSq).coerceAtMost(1f)
            val normX = joystickX / mag
            val normY = joystickY / mag

            val yawRad = Math.toRadians(yawDegrees.toDouble())
            val forwardX = -sin(yawRad).toFloat()
            val forwardZ = -cos(yawRad).toFloat()
            val rightX = cos(yawRad).toFloat()
            val rightZ = -sin(yawRad).toFloat()

            val moveX = (forwardX * normY + rightX * normX) * moveSpeed * mag * dt
            val moveZ = (forwardZ * normY + rightZ * normX) * moveSpeed * mag * dt

            playerX = (playerX + moveX).coerceIn(-14f, 14f)
            playerZ = (playerZ + moveZ).coerceIn(-14f, 14f)
        }

        // 2. Decay weapon swing animation
        synchronized(weaponsLock) {
            if (_spawnedWeapons.isNotEmpty()) {
                for (i in _spawnedWeapons.indices) {
                    val w = _spawnedWeapons[i]
                    if (w.swingProgress > 0f) {
                        _spawnedWeapons[i] = w.copy(swingProgress = (w.swingProgress - dt * 2.5f).coerceAtLeast(0f))
                    }
                }
            }
        }

        // 3. Update gore particles
        synchronized(goreLock) {
            val iter = _goreParticles.iterator()
            while (iter.hasNext()) {
                val p = iter.next()
                val nextLife = p.life - dt
                if (nextLife <= 0f) {
                    iter.remove()
                } else {
                    val nextVy = p.vy - 9.8f * dt
                    val nextY = (p.y + nextVy * dt).coerceAtLeast(0.05f)
                    iter.remove()
                    // Re-add updated particle
                    _goreParticles.add(
                        p.copy(
                            x = p.x + p.vx * dt,
                            y = nextY,
                            z = p.z + p.vz * dt,
                            vy = nextVy,
                            life = nextLife
                        )
                    )
                }
            }
        }

        // 4. NPC Dummy 3-second respawn timer
        if (isDummyDown) {
            respawnTimer = (respawnTimer - dt).coerceAtLeast(0f)
            if (respawnTimer <= 0f) {
                respawnDummy()
            }
        }
    }

    fun respawnDummy() {
        dummyHealth = maxDummyHealth
        isDummyDown = false
        isLimbDetached = false
        ragdollTiltAngle = 0f
        respawnTimer = 0f
        lastVocalReaction = null
    }
}
