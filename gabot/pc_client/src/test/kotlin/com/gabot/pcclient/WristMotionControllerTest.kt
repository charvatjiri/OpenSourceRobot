package com.gabot.pcclient

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WristMotionControllerTest {
    @Test
    fun `mode is selected and acknowledged before enabling wrist`() {
        val f = Fixture(acknowledgeMode = false)
        assertEquals(listOf("wrist mode serial"), f.sent)
        assertFalse(f.controller.isReady)
        f.controller.press(WristAxis.HORIZONTAL, 1)
        assertEquals(1, f.sent.size)
        f.controller.onLine("OK wrist mode serial")
        f.controller.step(WristAxis.HORIZONTAL, 1)
        assertEquals(1, f.sent.size)
        f.controller.press(WristAxis.HORIZONTAL, 1)
        assertEquals("wrist horizontal start 1 20", f.sent.last())
    }

    @Test
    fun `hold sends one start and paced keepalives`() {
        val f = Fixture()
        f.controller.press(WristAxis.HORIZONTAL, 1)
        f.time = 99L
        f.controller.step(WristAxis.HORIZONTAL, 1)
        assertEquals(listOf("wrist horizontal start 1 20"), f.sent)
        f.time = 100L
        f.controller.step(WristAxis.HORIZONTAL, 1)
        assertEquals(listOf("wrist horizontal start 1 20", "wrist horizontal keepalive 1"), f.sent)
    }

    @Test
    fun `release ends session and late reply cannot restart it`() {
        val f = Fixture()
        f.controller.press(WristAxis.VERTICAL, -1)
        f.controller.release(WristAxis.VERTICAL, -1)
        f.controller.onLine("OK wrist vertical start 1 -20")
        f.time = 1_000L
        f.controller.step(WristAxis.VERTICAL, -1)
        assertEquals(listOf("wrist vertical start 1 -20", "wrist vertical stop 1"), f.sent)
    }

    @Test
    fun `long scheduling gap never sends catch up starts`() {
        val f = Fixture()
        f.controller.press(WristAxis.VERTICAL, -1)
        f.time = 1_000L
        f.controller.step(WristAxis.VERTICAL, -1)
        assertEquals(listOf("wrist vertical start 1 -20", "wrist vertical keepalive 1"), f.sent)
    }

    @Test
    fun `fault requires a fresh physical press and a new session id`() {
        val f = Fixture()
        f.controller.press(WristAxis.HORIZONTAL, 1)
        f.controller.onLine("ERR: wrist horizontal fault watchdog")
        val stopped = f.sent.toList()
        f.time = 100L
        repeat(5) { f.controller.step(WristAxis.HORIZONTAL, 1) }
        f.controller.onLine("OK wrist horizontal keepalive 1")
        assertEquals(stopped, f.sent)
        f.controller.release(WristAxis.HORIZONTAL, 1)
        f.controller.press(WristAxis.HORIZONTAL, 1)
        assertEquals("wrist horizontal start 2 20", f.sent.last())
        assertEquals(1, f.errors.size)
    }

    @Test
    fun `both axes stop on focus loss or shutdown`() {
        val f = Fixture()
        f.controller.press(WristAxis.HORIZONTAL, 1)
        f.controller.press(WristAxis.VERTICAL, -1)
        f.controller.stopAll()
        assertEquals(listOf("wrist horizontal start 1 20", "wrist vertical start 1 -20",
            "wrist horizontal speed 0", "wrist vertical speed 0"), f.sent)
        f.time = 100L
        f.controller.step(WristAxis.HORIZONTAL, 1)
        f.controller.stopAll()
        assertEquals(4, f.sent.size)
    }

    @Test
    fun `old button repeat or release cannot override a new direction`() {
        val f = Fixture()
        f.controller.press(WristAxis.HORIZONTAL, 1)
        f.controller.press(WristAxis.HORIZONTAL, -1)
        f.time = 100L
        f.controller.step(WristAxis.HORIZONTAL, 1)
        f.controller.release(WristAxis.HORIZONTAL, 1)
        assertEquals("wrist horizontal start 2 -20", f.sent.last())
        f.controller.release(WristAxis.HORIZONTAL, -1)
        assertEquals("wrist horizontal stop 2", f.sent.last())
    }

    @Test
    fun `firmware handshake error leaves controls disabled`() {
        val f = Fixture(acknowledgeMode = false)
        f.controller.onLine("ERR: unknown command: wrist mode serial")
        assertFalse(f.controller.isReady)
        assertTrue(f.errors.single().contains("3.1.6"))
        f.controller.press(WristAxis.HORIZONTAL, 1)
        assertEquals(1, f.sent.size)
    }

    @Test
    fun `reconnection negotiates mode without restarting held motion`() {
        val f = Fixture()
        f.controller.press(WristAxis.HORIZONTAL, 1)
        f.controller.onConnectionChanged(false)
        f.controller.onConnectionChanged(true)
        f.controller.onLine("OK wrist mode serial")
        f.time = 100L
        f.controller.step(WristAxis.HORIZONTAL, 1)
        assertEquals("wrist mode serial", f.sent.last())
        f.controller.press(WristAxis.HORIZONTAL, -1)
        assertEquals("wrist horizontal start 1 -20", f.sent.last())
    }

    @Test
    fun `manual radio selection stops local sessions and disables wrist`() {
        val f = Fixture()
        f.controller.press(WristAxis.HORIZONTAL, 1)
        f.controller.onLine("OK wrist mode radio")
        f.time = 100L
        f.controller.step(WristAxis.HORIZONTAL, 1)
        assertEquals(1, f.sent.size)
        assertFalse(f.controller.isReady)
    }

    @Test
    fun `send failure cannot be retried by repeat callbacks`() {
        val f = Fixture()
        f.sendSucceeds = false
        f.controller.press(WristAxis.VERTICAL, -1)
        val stopped = f.sent.toList()
        f.time = 100L
        repeat(5) { f.controller.step(WristAxis.VERTICAL, -1) }
        assertEquals(stopped, f.sent)
        assertEquals("wrist vertical speed 0", f.sent.last())
    }

    @Test
    fun `session counter wraps within firmware integer range`() {
        val f = Fixture()
        repeat(32767) {
            f.controller.press(WristAxis.HORIZONTAL, 1)
            f.controller.release(WristAxis.HORIZONTAL, 1)
        }
        f.controller.press(WristAxis.HORIZONTAL, 1)
        assertEquals("wrist horizontal start 1 20", f.sent.last())
    }

    private class Fixture(acknowledgeMode: Boolean = true) {
        val sent = mutableListOf<String>()
        val errors = mutableListOf<String>()
        var time = 0L
        var sendSucceeds = true
        val controller = WristMotionController(
            send = { sent.add(it); sendSucceeds }, onError = { errors.add(it) }, nowMs = { time }
        )
        init {
            controller.onConnectionChanged(true)
            if (acknowledgeMode) {
                controller.onLine("OK wrist mode serial")
                sent.clear()
            }
        }
    }
}
