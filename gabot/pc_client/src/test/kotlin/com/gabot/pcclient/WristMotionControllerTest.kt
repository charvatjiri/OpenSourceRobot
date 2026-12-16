package com.gabot.pcclient

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WristMotionControllerTest {
    @Test
    fun `hold sends speed and heartbeat rather than position steps`() {
        val f = Fixture()
        f.controller.step(WristAxis.HORIZONTAL, 1)
        f.time = 99L
        f.controller.step(WristAxis.HORIZONTAL, 1)
        assertEquals(listOf("wrist horizontal speed 20"), f.sent)
        f.time = 100L
        f.controller.step(WristAxis.HORIZONTAL, 1)
        assertEquals(List(2) { "wrist horizontal speed 20" }, f.sent)
    }

    @Test
    fun `release sends immediate zero and late reply cannot restart movement`() {
        val f = Fixture()
        f.controller.step(WristAxis.VERTICAL, -1)
        f.controller.release(WristAxis.VERTICAL, -1)
        f.controller.onLine("OK wrist vertical speed -20")
        f.time = 1_000L
        assertEquals(listOf("wrist vertical speed -20", "wrist vertical speed 0"), f.sent)
    }

    @Test
    fun `missing replies do not create position bursts or catch up heartbeats`() {
        val f = Fixture()
        f.controller.step(WristAxis.VERTICAL, -1)
        f.time = 1_000L
        f.controller.step(WristAxis.VERTICAL, -1)
        assertEquals(List(2) { "wrist vertical speed -20" }, f.sent)
    }

    @Test
    fun `axes have independent heartbeats and stop together on shutdown`() {
        val f = Fixture()
        f.controller.step(WristAxis.HORIZONTAL, 1)
        f.controller.step(WristAxis.VERTICAL, -1)
        f.controller.stopAll()
        assertEquals(listOf("wrist horizontal speed 20", "wrist vertical speed -20",
            "wrist horizontal speed 0", "wrist vertical speed 0"), f.sent)
        f.controller.stopAll()
        assertEquals(4, f.sent.size)
    }

    @Test
    fun `old button release does not cancel new direction`() {
        val f = Fixture()
        f.controller.step(WristAxis.HORIZONTAL, 1)
        f.controller.step(WristAxis.HORIZONTAL, -1)
        f.controller.release(WristAxis.HORIZONTAL, 1)
        assertEquals("wrist horizontal speed -20", f.sent.last())
        f.controller.release(WristAxis.HORIZONTAL, -1)
        assertEquals("wrist horizontal speed 0", f.sent.last())
    }

    @Test
    fun `old firmware or serial errors stop both axes and block further motion`() {
        val f = Fixture()
        f.controller.step(WristAxis.HORIZONTAL, 1)
        f.controller.step(WristAxis.VERTICAL, 1)
        f.controller.onLine("ERR: invalid wrist horizontal value")
        val stopped = f.sent.toList()
        f.time = 100L
        f.controller.step(WristAxis.HORIZONTAL, 1)
        assertEquals(stopped, f.sent)
        assertEquals(listOf("wrist horizontal speed 0", "wrist vertical speed 0"),
            f.sent.takeLast(2))
        assertEquals(1, f.errors.size)
    }

    @Test
    fun `disconnect clears holds and reconnection does not resume automatically`() {
        val f = Fixture()
        f.controller.step(WristAxis.HORIZONTAL, 1)
        f.controller.onConnectionChanged()
        f.controller.release(WristAxis.HORIZONTAL, 1)
        f.controller.onLine("OK wrist horizontal speed 20")
        assertEquals(1, f.sent.size)
        f.controller.step(WristAxis.HORIZONTAL, -1)
        assertEquals("wrist horizontal speed -20", f.sent.last())
    }

    @Test
    fun `send failure stops attempts until reconnect`() {
        val sent = mutableListOf<String>()
        val controller = WristMotionController(send = { sent.add(it); false }, onError = {})
        controller.step(WristAxis.VERTICAL, -1)
        val stopped = sent.toList()
        repeat(5) { controller.step(WristAxis.VERTICAL, -1) }
        assertEquals(stopped, sent)
        assertEquals("wrist vertical speed 0", sent.last())
    }

    @Test
    fun `neutral input never starts movement`() {
        val f = Fixture()
        f.controller.step(WristAxis.HORIZONTAL, 0)
        f.controller.release(WristAxis.HORIZONTAL, 0)
        assertTrue(f.sent.isEmpty())
    }

    private class Fixture {
        val sent = mutableListOf<String>()
        val errors = mutableListOf<String>()
        var time = 0L
        val controller = WristMotionController(
            send = { sent.add(it) }, onError = { errors.add(it) }, nowMs = { time }
        )
    }
}
