package com.gabot.pcclient

import com.gabot.shared.ControllerCommands

internal enum class WristAxis { HORIZONTAL, VERTICAL }

// UI press starts a session; repeat callbacks can only keep that session alive.
internal class WristMotionController(
    private val send: (String) -> Boolean,
    private val onError: (String) -> Unit,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private data class Run(val id: Int, val direction: Int, var lastSent: Long)
    private val runs = mutableMapOf<WristAxis, Run>()
    private val sequence = mutableMapOf<WristAxis, Int>()
    private var ready = false
    private var modePending = false
    val isReady: Boolean get() = ready

    fun press(axis: WristAxis, delta: Int) {
        val direction = delta.coerceIn(-1, 1)
        if (direction == 0) return
        if (!ready) {
            onError("Wrist serial mode is not ready; firmware 3.1.6 or later is required")
            return
        }
        val id = ((sequence[axis] ?: 0) % 32767) + 1
        sequence[axis] = id
        val run = Run(id, direction, nowMs())
        runs[axis] = run
        val command = when (axis) {
            WristAxis.HORIZONTAL -> ControllerCommands.wristHorizontalStart(id, direction * SPEED_DEGREES_PER_SECOND)
            WristAxis.VERTICAL -> ControllerCommands.wristVerticalStart(id, direction * SPEED_DEGREES_PER_SECOND)
        }
        if (!send(command)) stopAll()
    }

    fun step(axis: WristAxis, delta: Int) {
        val run = runs[axis] ?: return
        if (!ready || run.direction != delta.coerceIn(-1, 1)) return
        val now = nowMs()
        if (now - run.lastSent < HEARTBEAT_MS) return
        run.lastSent = now
        val command = when (axis) {
            WristAxis.HORIZONTAL -> ControllerCommands.wristHorizontalKeepalive(run.id)
            WristAxis.VERTICAL -> ControllerCommands.wristVerticalKeepalive(run.id)
        }
        if (!send(command)) stopAll()
    }

    fun release(axis: WristAxis, delta: Int) {
        val run = runs[axis] ?: return
        if (run.direction != delta.coerceIn(-1, 1)) return
        runs.remove(axis)
        val command = when (axis) {
            WristAxis.HORIZONTAL -> ControllerCommands.wristHorizontalStop(run.id)
            WristAxis.VERTICAL -> ControllerCommands.wristVerticalStop(run.id)
        }
        send(command)
    }

    fun stopAll() {
        val active = runs.keys.toList()
        runs.clear()
        active.forEach { axis ->
            send(when (axis) {
                WristAxis.HORIZONTAL -> ControllerCommands.wristHorizontalSpeed(0)
                WristAxis.VERTICAL -> ControllerCommands.wristVerticalSpeed(0)
            })
        }
    }

    fun onLine(line: String) {
        if (line == "OK wrist mode serial" || line == "OK wrist mode radio") {
            runs.clear()
            sequence.clear()
            modePending = false
            ready = line == "OK wrist mode serial"
        } else if (line.startsWith("ERR", ignoreCase = true)) {
            if (modePending) {
                modePending = false
                ready = false
                onError("Cannot select wrist serial mode; check USB and firmware 3.1.6+: $line")
            } else if (runs.isNotEmpty()) {
                stopAll()
                onError("Wrist stopped; release and press again to start a new session: $line")
            }
        }
        // ACKs and status snapshots never start movement or renew a failed session.
    }

    fun onConnectionChanged(connected: Boolean) {
        runs.clear()
        sequence.clear()
        ready = false
        modePending = connected
        if (connected && !send(ControllerCommands.WRIST_MODE_SERIAL)) {
            modePending = false
            onError("Failed to select wrist serial mode")
        }
    }

    companion object {
        const val HEARTBEAT_MS = 100L
        const val SPEED_DEGREES_PER_SECOND = 20
    }
}
