package com.gabot.pcclient

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WristMotionControllerTest {
    @Test
    fun `delayed acknowledgement does not queue or skip positions`() {
        val fixture = Fixture()
        fixture.controller.step(WristAxis.HORIZONTAL, 1)
        repeat(30) { fixture.controller.step(WristAxis.HORIZONTAL, 1) }
        assertEquals(listOf("wrist horizontal 81"), fixture.sent)
        assertEquals(81, fixture.controller.position.horizontal)

        fixture.controller.onLine("OK motor 81")
        fixture.controller.step(WristAxis.HORIZONTAL, 1)
        assertEquals(listOf("wrist horizontal 81", "wrist horizontal 82"), fixture.sent)
    }

    @Test
    fun `late reply after release cannot start another movement`() {
        val fixture = Fixture()
        fixture.controller.step(WristAxis.VERTICAL, -1)
        repeat(5) { fixture.controller.step(WristAxis.VERTICAL, -1) }
        fixture.controller.onLine("OK motor 99")
        assertEquals(listOf("wrist vertical 99"), fixture.sent)
    }

    @Test
    fun `telemetry and unrelated acknowledgements do not release pacing`() {
        val fixture = Fixture()
        fixture.controller.step(WristAxis.VERTICAL, -1)
        listOf("12.05 V", "OK wheels fb 0", "OK motor 120").forEach {
            fixture.controller.onLine(it)
            fixture.controller.step(WristAxis.VERTICAL, -1)
        }
        assertEquals(listOf("wrist vertical 99"), fixture.sent)
    }

    @Test
    fun `both axes share a single outstanding command`() {
        val fixture = Fixture()
        fixture.controller.step(WristAxis.HORIZONTAL, 1)
        fixture.controller.step(WristAxis.VERTICAL, -1)
        assertEquals(1, fixture.sent.size)
        fixture.controller.onLine("OK motor 81")
        fixture.controller.step(WristAxis.VERTICAL, -1)
        assertEquals(listOf("wrist horizontal 81", "wrist vertical 99"), fixture.sent)
    }

    @Test
    fun `timeout blocks further motion until reconnection without flooding errors`() {
        val fixture = Fixture()
        fixture.controller.step(WristAxis.VERTICAL, -1)
        fixture.timeMs = 1_500L
        repeat(10) { fixture.controller.step(WristAxis.VERTICAL, -1) }
        fixture.controller.onLine("OK motor 99")
        fixture.controller.step(WristAxis.VERTICAL, -1)
        assertEquals(1, fixture.sent.size)
        assertEquals(1, fixture.errors.size)
        fixture.controller.onConnectionChanged()
        fixture.controller.step(WristAxis.VERTICAL, -1)
        assertEquals("wrist vertical 98", fixture.sent.last())
    }

    @Test
    fun `failed transmission does not advance local position`() {
        val controller = WristMotionController(send = { false }, onError = {})
        controller.step(WristAxis.HORIZONTAL, 1)
        assertEquals(80, controller.position.horizontal)
    }

    @Test
    fun `manual positioning and reconnection preserve the next step origin`() {
        val fixture = Fixture()
        fixture.controller.observeManualCommand("WRIST horizontal 120\n")
        fixture.controller.onConnectionChanged()
        fixture.controller.step(WristAxis.HORIZONTAL, -1)
        assertEquals(listOf("wrist horizontal 119"), fixture.sent)
    }

    @Test
    fun `range boundaries produce no redundant commands`() {
        val fixture = Fixture()
        fixture.controller.observeManualCommand("wrist horizontal 150")
        fixture.controller.observeManualCommand("wrist vertical 50")
        fixture.controller.step(WristAxis.HORIZONTAL, 1)
        fixture.controller.step(WristAxis.VERTICAL, -1)
        assertTrue(fixture.sent.isEmpty())
    }

    @Test
    fun `error response stops repetition`() {
        val fixture = Fixture()
        fixture.controller.step(WristAxis.VERTICAL, -1)
        fixture.controller.onLine("ERR: serial disconnected")
        repeat(10) { fixture.controller.step(WristAxis.VERTICAL, -1) }
        assertEquals(1, fixture.sent.size)
        assertEquals(1, fixture.errors.size)
    }

    private class Fixture {
        val sent = mutableListOf<String>()
        val errors = mutableListOf<String>()
        var timeMs = 0L
        val controller = WristMotionController(
            send = { sent.add(it) }, onError = { errors.add(it) }, nowMs = { timeMs }
        )
    }
}
