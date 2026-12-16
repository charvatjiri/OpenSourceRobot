package com.gabotapp

import androidx.camera.core.ImageAnalysis
import org.junit.Assert.*
import org.junit.Test

class HighLevelIntegrationTest {
    @Test
    fun collectSearchesCentersApproachesVerifiesAndGrabs() {
        val robot = Robot()
        robot.receive("hl:{\"action\":\"collect\",\"object\":\"apple\"}")
        assertEquals("wheels rl 15", robot.serial.commands.last())
        robot.finishMovement(350L) { robot.see(0.2f) }
        assertEquals("wheels rl -15", robot.serial.commands.last())
        robot.finishMovement(250L) { robot.see(0.5f) }
        assertEquals("wheels fb 15", robot.serial.commands.last())
        robot.finishMovement(350L) { robot.see(0.5f) }
        robot.ack()
        robot.ack()
        robot.ack()
        robot.scheduler.advanceBy(500L)
        robot.ack()

        assertEquals(listOf(
            "wheels rl 15", "wheels rl 0", "wheels rl -15", "wheels rl 0",
            "wheels fb 15", "wheels fb 0", "wheels fb 0", "wheels rl 0",
            "grab 0", "grab 1"
        ), robot.serial.commands)
        assertEquals("OK hl collect_apple", robot.responses.last())
        assertEquals(HighLevelController.State.COMPLETED, robot.controller.state)
        assertTrue(robot.responses.contains("INFO hl step 3/4 grab_0"))
    }

    @Test
    fun lostObjectAfterApproachReturnsToSearchWithoutGrabbing() {
        val robot = Robot()
        robot.see(0.5f)
        robot.receive("hl:{\"action\":\"collect\",\"object\":\"apple\"}")
        robot.finishMovement(350L) { robot.vision.latestResult = VisionModule.Result.EMPTY }

        assertEquals("wheels rl 15", robot.serial.commands.last())
        assertEquals(CollectStage.SEARCH_OBJECT, robot.controller.currentState().collectStage)
        assertFalse(robot.serial.commands.any { it.startsWith("grab") })
        assertFalse(robot.responses.any { it.startsWith("OK hl collect") })
    }

    @Test
    fun searchExhaustionStopsAndReportsFailureOnce() {
        val robot = Robot(RobotConfig(maximumSearchAttempts = 2))
        robot.receive("hl:{\"action\":\"collect\",\"object\":\"apple\"}")
        repeat(2) { robot.finishMovement(350L) {} }

        assertEquals(HighLevelController.State.FAILED, robot.controller.state)
        assertEquals("ERR hl object_not_found_after_2_attempts", robot.responses.last())
        assertEquals(robot.config.failStopCommands,
            robot.serial.commands.takeLast(robot.config.failStopCommands.size))
        val count = robot.serial.commands.size
        robot.scheduler.advanceBy(10_000L)
        assertEquals(count, robot.serial.commands.size)
    }

    @Test
    fun stopDuringMovementCancelsScheduledWorkAndRunsSafeStop() {
        val robot = Robot()
        robot.receive("hl:{\"action\":\"collect\",\"object\":\"apple\"}")
        robot.ack()
        robot.receive("hl:{\"action\":\"stop\"}")
        repeat(SerialCommandExecutor.STOP_COMMANDS.size) { robot.ack() }
        val commands = robot.serial.commands.toList()
        robot.scheduler.advanceBy(10_000L)

        assertEquals(listOf("wheels rl 15") + SerialCommandExecutor.STOP_COMMANDS, commands)
        assertEquals(commands, robot.serial.commands)
        assertEquals("OK hl stop", robot.responses.last())
        assertFalse(robot.controller.isActive)
    }

    @Test
    fun pauseStatusResumeAndCancelUseCurrentVisionWithoutDelayedMotion() {
        val robot = Robot()
        robot.receive("hl:{\"action\":\"collect\",\"object\":\"apple\"}")
        robot.ack()
        robot.receive("hl:pause")
        val pausedCommands = robot.serial.commands.toList()
        robot.scheduler.advanceBy(10_000L)
        assertEquals(pausedCommands, robot.serial.commands)
        robot.receive("hl:status")
        assertTrue(robot.responses.last().contains("active=collect_apple state=PAUSED"))
        robot.see(0.5f)
        robot.receive("hl:resume")
        assertEquals("wheels fb 15", robot.serial.commands.last())
        robot.receive("hl:cancel")
        assertEquals("OK hl cancel", robot.responses.last())
        assertEquals(HighLevelController.State.IDLE, robot.controller.state)
        val canceledCommands = robot.serial.commands.toList()
        robot.scheduler.advanceBy(10_000L)
        assertEquals(canceledCommands, robot.serial.commands)
    }

    @Test
    fun telemetryDoesNotAcknowledgeCommandAndTimeoutStopsOnce() {
        val robot = Robot()
        robot.receive("hl:{\"action\":\"look\",\"direction\":\"left\"}")
        robot.serial.emit("12.05 V")
        robot.scheduler.advanceBy(1_000L)

        assertEquals("ERR hl timeout_waiting_for_shoulder_horizontal_-40", robot.responses.last())
        assertEquals(listOf("shoulder horizontal -40") + robot.config.failStopCommands,
            robot.serial.commands)
        val responses = robot.responses.toList()
        robot.serial.emit("OK shoulder horizontal -40")
        robot.scheduler.advanceBy(10_000L)
        assertEquals(responses, robot.responses)
    }

    @Test
    fun serialDisconnectCancelsPendingWorkImmediately() {
        val robot = Robot()
        robot.receive("hl:{\"action\":\"look\",\"direction\":\"right\"}")
        robot.ack()
        robot.serial.disconnect()
        robot.scheduler.advanceBy(10_000L)

        assertEquals(listOf("shoulder horizontal 40"), robot.serial.commands)
        assertEquals(HighLevelController.State.FAILED, robot.controller.state)
        robot.receive("hl:status")
        assertTrue(robot.responses.last().contains("serial=disconnected"))
    }

    @Test
    fun bluetoothDisconnectStopsAndPreventsQueuedCommands() {
        val robot = Robot()
        robot.receive("hl:{\"action\":\"collect\",\"object\":\"apple\"}")
        robot.controller.cancel("bluetooth client disconnected", failStop = true)
        val stopped = robot.serial.commands.toList()
        robot.scheduler.advanceBy(10_000L)

        assertEquals(listOf("wheels rl 15") + robot.config.failStopCommands, stopped)
        assertEquals(stopped, robot.serial.commands)
        assertEquals(HighLevelController.State.FAILED, robot.controller.state)
    }

    @Test
    fun invalidJsonNeverSendsSerialCommands() {
        val robot = Robot()
        robot.receive("hl:{broken")
        assertTrue(robot.responses.single().startsWith("ERR hl invalid_high-level_JSON"))
        assertTrue(robot.serial.commands.isEmpty())
    }

    private class Robot(val config: RobotConfig = RobotConfig()) : SerialInterface.SerialListener {
        val serial = FakeSerial()
        val vision = FakeVision()
        val scheduler = FakeCommandScheduler()
        val responses = mutableListOf<String>()
        private val parser = HighLevelCommandParser()
        private val formatter = HighLevelResponseFormatter()
        private var lastSerialResponse: String? = null
        val executor = SerialCommandExecutor(
            sendCommand = ::send,
            sendFailStopCommand = ::send,
            onLog = {}, onComplete = {}, timeoutMs = 1_000L,
            failStopCommands = config.failStopCommands, scheduler = scheduler
        )
        val controller = HighLevelController(
            planner = CommandPlanner(config), serialExecutor = executor,
            stateProvider = {
                RobotState(serial.isConnected, true, true, vision.latestResult,
                    lastSerialResponse = lastSerialResponse)
            },
            sendResponse = responses::add, onLog = {}
        )

        init { serial.listener = this }

        private fun send(command: String): Boolean {
            if (!serial.isConnected) return false
            serial.send("$command\n")
            return true
        }

        fun receive(message: String) {
            when (val parsed = parser.parse(message)) {
                is HighLevelCommandParser.ParseResult.Success -> controller.handle(parsed.command)
                is HighLevelCommandParser.ParseResult.Error -> responses.add(formatter.error(parsed.message))
            }
        }

        fun ack() = serial.emit("OK ${serial.commands.last()}")

        fun finishMovement(duration: Long, updateVision: () -> Unit) {
            ack()
            scheduler.advanceBy(duration)
            updateVision()
            ack()
            scheduler.advanceBy(config.cameraSettleMs)
        }

        fun see(x: Float) {
            vision.latestResult = VisionModule.Result(true, "apple_red", x, 0.5f,
                0.2f, 0.2f, 0.9f, 0.9f, 640, 480, 1L)
        }

        override fun onDataReceived(data: String) {
            lastSerialResponse = data.trim()
            executor.onSerialLine(data.trim())
        }
        override fun onConnectionStateChanged(connected: Boolean) {
            if (!connected) controller.cancel("serial disconnected", failStop = false)
        }
        override fun onError(message: String) = Unit
    }

    private class FakeSerial : SerialInterface {
        override var listener: SerialInterface.SerialListener? = null
        override var isConnected = true
        val commands = mutableListOf<String>()
        override fun findDevices() = emptyList<SerialInterface.DeviceInfo>()
        override fun connect(deviceIndex: Int) { isConnected = true }
        override fun send(data: String) {
            check(isConnected)
            check(data.endsWith("\n"))
            commands += data.trimEnd('\n')
        }
        override fun sendBytes(data: ByteArray) = send(data.toString(Charsets.UTF_8))
        override fun disconnect() {
            isConnected = false
            listener?.onConnectionStateChanged(false)
        }
        override fun destroy() = disconnect()
        fun emit(line: String) { listener?.onDataReceived("$line\r\n") }
    }

    private class FakeVision : VisionModule {
        override var latestResult = VisionModule.Result.EMPTY
        override val imageAnalysis: ImageAnalysis
            get() = error("CameraX must not be accessed by JVM integration tests")
        override fun close() = Unit
    }
}
