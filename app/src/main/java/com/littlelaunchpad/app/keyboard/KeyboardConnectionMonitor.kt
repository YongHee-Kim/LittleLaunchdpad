package com.littlelaunchpad.app.keyboard

import android.content.Context
import android.content.pm.ApplicationInfo
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.InputDevice

/** The facts about an input device that decide whether it can play. */
data class KeyboardInfo(
    val id: Int,
    val isVirtual: Boolean,
    val isAlphabetic: Boolean,
    /** Null where Android cannot tell (before API 29). */
    val isExternal: Boolean?,
    val isEnabled: Boolean,
)

/**
 * A play keyboard is a full physical keyboard plugged in or connected over Bluetooth or USB.
 * The on-screen IME (a virtual device), built-in buttons and remotes never qualify, and a
 * paired Bluetooth keyboard that is not connected has no input device at all.
 *
 * [allowBuiltIn] also accepts a built-in full keyboard. Debug builds use it so the PC keyboard,
 * which the Android Emulator reports as the built-in "qwerty2", can test the playground.
 */
fun KeyboardInfo.canPlay(allowBuiltIn: Boolean = false): Boolean =
    !isVirtual && isAlphabetic && isEnabled && (allowBuiltIn || isExternal != false)

/**
 * Tracks connected play keyboards through [InputManager] and reports every change on the main
 * thread. Call [start] and [stop] with the screen's visible lifetime.
 */
class KeyboardConnectionMonitor(
    context: Context,
    private val onChange: () -> Unit,
) {
    private val inputManager = context.getSystemService(InputManager::class.java)
    private val allowBuiltIn =
        context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    private val handler = Handler(Looper.getMainLooper())
    private var keyboards: Set<Int> = emptySet()
    private var started = false

    val isConnected: Boolean get() = keyboards.isNotEmpty()

    private val listener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = refresh()
        override fun onInputDeviceRemoved(deviceId: Int) = refresh()
        override fun onInputDeviceChanged(deviceId: Int) = refresh()
    }

    fun start() {
        if (started) return
        started = true
        inputManager.registerInputDeviceListener(listener, handler)
        refresh()
    }

    fun stop() {
        if (!started) return
        started = false
        inputManager.unregisterInputDeviceListener(listener)
    }

    /**
     * True when [deviceId] is a connected play keyboard. An unknown id is checked again, since
     * a new keyboard's first press can arrive before its added callback.
     */
    fun accepts(deviceId: Int): Boolean {
        if (deviceId in keyboards) return true
        refresh()
        return deviceId in keyboards
    }

    private fun refresh() {
        val current = inputManager.inputDeviceIds.asList()
            .mapNotNull { id -> inputManager.getInputDevice(id)?.let(::describe) }
            .filter { it.canPlay(allowBuiltIn) }
            .map { it.id }
            .toSet()
        if (current == keyboards) return
        keyboards = current
        onChange()
    }

    private fun describe(device: InputDevice) = KeyboardInfo(
        id = device.id,
        isVirtual = device.isVirtual,
        isAlphabetic = device.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC,
        isExternal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) device.isExternal else null,
        isEnabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) device.isEnabled else true,
    )
}
