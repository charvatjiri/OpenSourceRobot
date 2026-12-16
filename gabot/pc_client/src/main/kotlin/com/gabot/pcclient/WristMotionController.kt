package com.gabot.pcclient

import com.gabot.shared.ControllerCommands
import com.gabot.shared.WristPosition

internal enum class WristAxis { HORIZONTAL, VERTICAL }

// Used on the UI thread, including serial callbacks. There is no queue of targets.
internal class WristMotionController(
    private val send: (String) -> Boolean,
    private val onError: (String) -> Unit,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val responseTimeoutMs: Long = 1_500L
) {
    var position = WristPosition()
        private set
    private var pendingPosition: Int? = null
    private var sentAtMs = 0L
    private var blocked = false

    fun step(axis: WristAxis, delta: Int) {
        if (blocked) return
        if (pendingPosition != null) {
            if (nowMs() - sentAtMs >= responseTimeoutMs) {
                blocked = true
                onError("Wrist response timed out; reconnect before continuing wrist movement")
            }
            return
        }
        val next = when (axis) {
            WristAxis.HORIZONTAL -> position.moveHorizontal(delta.coerceIn(-1, 1))
            WristAxis.VERTICAL -> position.moveVertical(delta.coerceIn(-1, 1))
        }
        if (next == position) return
        val value = when (axis) {
            WristAxis.HORIZONTAL -> next.horizontal
            WristAxis.VERTICAL -> next.vertical
        }
        val command = when (axis) {
            WristAxis.HORIZONTAL -> ControllerCommands.wristHorizontal(value)
            WristAxis.VERTICAL -> ControllerCommands.wristVertical(value)
        }
        // Establish the outstanding command before sending: failures may call back immediately.
        pendingPosition = value
        sentAtMs = nowMs()
        if (send(command)) {
            position = next
        } else {
            pendingPosition = null
        }
    }

    fun onLine(line: String) {
        if (pendingPosition == null) return
        if (line.trim() == "OK motor $pendingPosition") {
            pendingPosition = null
        } else if (line.startsWith("ERR", ignoreCase = true)) {
            blocked = true
            onError("Wrist movement rejected: $line")
        }
        // Acknowledgements never initiate another movement; only a held button can.
    }

    fun onConnectionChanged() {
        pendingPosition = null
        blocked = false
    }

    fun observeManualCommand(command: String) {
        val parts = command.trim().lowercase().split(Regex("\\s+"))
        if (parts.size != 3 || parts[0] != "wrist") return
        val value = parts[2].toIntOrNull() ?: return
        position = when (parts[1]) {
            "horizontal" -> if (value in WristPosition.HORIZONTAL_MIN..WristPosition.HORIZONTAL_MAX) {
                position.copy(horizontal = value)
            } else position
            "vertical" -> if (value in WristPosition.VERTICAL_MIN..WristPosition.VERTICAL_MAX) {
                position.copy(vertical = value)
            } else position
            else -> position
        }
    }
}
