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
