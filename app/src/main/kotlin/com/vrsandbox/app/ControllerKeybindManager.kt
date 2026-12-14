package com.vrsandbox.app

import android.content.Context
import android.view.KeyEvent

object ControllerKeybindManager {

    enum class GameAction(val label: String, val defaultKeyCode: Int) {
        STRIKE("Strike / Attack", KeyEvent.KEYCODE_BUTTON_R1),
        GRAB_WEAPON("Grab Weapon (Table)", KeyEvent.KEYCODE_BUTTON_X),
        RECENTER_GYRO("Recenter Gyro", KeyEvent.KEYCODE_BUTTON_SELECT)
    }

    // Common physical controller keycodes across Joy-Con, PS4, and PS5
    val candidateKeyCodes = listOf(
        KeyEvent.KEYCODE_BUTTON_A,
        KeyEvent.KEYCODE_BUTTON_B,
        KeyEvent.KEYCODE_BUTTON_X,
        KeyEvent.KEYCODE_BUTTON_Y,
        KeyEvent.KEYCODE_BUTTON_L1,
        KeyEvent.KEYCODE_BUTTON_R1,
        KeyEvent.KEYCODE_BUTTON_L2,
        KeyEvent.KEYCODE_BUTTON_R2,
        KeyEvent.KEYCODE_BUTTON_THUMBL,
        KeyEvent.KEYCODE_BUTTON_THUMBR,
        KeyEvent.KEYCODE_BUTTON_START,
        KeyEvent.KEYCODE_BUTTON_SELECT
    )

    private const val PREFS_NAME = "vr_controller_keybinds"
    private val bindings = mutableMapOf<GameAction, Int>().apply {
        for (action in GameAction.entries) {
            put(action, action.defaultKeyCode)
        }
    }

    fun load(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        for (action in GameAction.entries) {
            bindings[action] = prefs.getInt(action.name, action.defaultKeyCode)
        }
    }

    fun getKeyCode(action: GameAction): Int {
        return bindings[action] ?: action.defaultKeyCode
    }

    fun setKeyCode(context: Context, action: GameAction, keyCode: Int) {
        bindings[action] = keyCode
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(action.name, keyCode)
            .apply()
    }

    fun cycleKeyCode(context: Context, action: GameAction): Int {
        val current = getKeyCode(action)
        val idx = candidateKeyCodes.indexOf(current)
        val next = candidateKeyCodes[(idx + 1) % candidateKeyCodes.size]
        setKeyCode(context, action, next)
        return next
    }

    fun actionForKeyCode(keyCode: Int): GameAction? {
        return bindings.entries.firstOrNull { it.value == keyCode }?.key
    }

    fun keyName(keyCode: Int): String {
        return when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> "A / Cross (×)"
            KeyEvent.KEYCODE_BUTTON_B -> "B / Circle (○)"
            KeyEvent.KEYCODE_BUTTON_X -> "X / Square (□)"
            KeyEvent.KEYCODE_BUTTON_Y -> "Y / Triangle (△)"
            KeyEvent.KEYCODE_BUTTON_L1 -> "L / L1"
            KeyEvent.KEYCODE_BUTTON_R1 -> "R / R1"
            KeyEvent.KEYCODE_BUTTON_L2 -> "ZL / L2"
            KeyEvent.KEYCODE_BUTTON_R2 -> "ZR / R2"
            KeyEvent.KEYCODE_BUTTON_THUMBL -> "L-Stick Click"
            KeyEvent.KEYCODE_BUTTON_THUMBR -> "R-Stick Click"
            KeyEvent.KEYCODE_BUTTON_START -> "+ / Options"
            KeyEvent.KEYCODE_BUTTON_SELECT -> "- / Share"
            else -> KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_")
        }
    }
}
