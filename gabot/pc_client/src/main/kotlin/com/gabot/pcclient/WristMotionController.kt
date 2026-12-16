package com.gabot.pcclient

import com.gabot.shared.ControllerCommands

internal enum class WristAxis { HORIZONTAL, VERTICAL }

// All calls run on the UI thread. The firmware integrates position locally.
internal class WristMotionController(
    private val send: (String) -> Boolean,
    private val onError: (String) -> Unit,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private val speeds = mutableMapOf<WristAxis, Int>()
    private val lastSent = mutableMapOf<WristAxis, Long>()
    private var blocked = false

    fun step(axis: WristAxis, delta: Int) {
        if (blocked) return
        val speed = delta.coerceIn(-1, 1) * SPEED_DEGREES_PER_SECOND
        if (speed == 0) return
        val now = nowMs()
        if (speeds[axis] == speed && now - (lastSent[axis] ?: now) < HEARTBEAT_MS) return
        speeds[axis] = speed
        lastSent[axis] = now
        if (!send(command(axis, speed))) {
            blocked = true
            stopAll()
        }
    }

    fun release(axis: WristAxis, delta: Int) {
        // An older button release must not stop a newer, opposite-direction press.
        if (speeds[axis] != delta.coerceIn(-1, 1) * SPEED_DEGREES_PER_SECOND) return
        speeds.remove(axis)
        lastSent.remove(axis)
        send(command(axis, 0))
    }

    fun stopAll() {
        val active = speeds.keys.toList()
        speeds.clear()
        lastSent.clear()
        active.forEach { send(command(it, 0)) }
    }

    fun onLine(line: String) {
        if (line.startsWith("ERR", ignoreCase = true) && speeds.isNotEmpty()) {
            blocked = true
            stopAll()
            onError("Wrist movement rejected; reconnect before retrying: $line")
        }
    }

    fun onConnectionChanged() {
        speeds.clear()
        lastSent.clear()
        blocked = false
    }

    private fun command(axis: WristAxis, speed: Int) = when (axis) {
        WristAxis.HORIZONTAL -> ControllerCommands.wristHorizontalSpeed(speed)
        WristAxis.VERTICAL -> ControllerCommands.wristVerticalSpeed(speed)
    }

    companion object {
        const val HEARTBEAT_MS = 100L
        const val SPEED_DEGREES_PER_SECOND = 20
    }
}
