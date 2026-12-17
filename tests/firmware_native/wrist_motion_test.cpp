#include "WristMotion.h"
#include <cassert>
#include <cmath>
#include <iostream>

static void advance(WristMotion& motion, uint32_t end, int speed) {
    for (uint32_t t = 20; t <= end; t += 20) {
        if (t % 100 == 0) motion.serialSpeed(speed, t);
        motion.update(t);
    }
}

int main() {
    {
        WristMotion motion(80, 10, 150);
        motion.begin(0);
        motion.serialSpeed(20, 0);
        assert(!motion.update(19));
        assert(motion.update(20));
        assert(motion.position() > 80 && motion.position() < 80.1f);
        assert(motion.velocity() > 0 && motion.velocity() < 20);
    }
    {
        WristMotion regular(80, 10, 150), jittered(80, 10, 150);
        regular.serialSpeed(20, 0);
        jittered.serialSpeed(20, 0);
        for (uint32_t t = 20; t <= 1'000; t += 20) {
            if (t % 100 == 0) regular.serialSpeed(20, t);
            if (t == 80 || t == 240 || t == 420 || t == 660 || t == 880) {
                jittered.serialSpeed(20, t);
            }
            regular.update(t);
            jittered.update(t);
            assert(std::fabs(regular.position() - jittered.position()) < 0.001f);
        }
    }
    {
        WristMotion motion(80, 10, 150);
        motion.serialSpeed(20, 0);
        advance(motion, 200, 20);
        motion.serialSpeed(0, 201);
        float stopped = motion.position();
        motion.update(220);
        motion.update(500);
        assert(motion.position() == stopped && motion.velocity() == 0);
    }
    {
        WristMotion motion(80, 10, 150);
        motion.serialSpeed(20, 0);
        for (uint32_t t = 20; t < 300; t += 20) motion.update(t);
        float stopped = motion.position();
        motion.update(300);
        motion.update(1'000);
        assert(motion.position() == stopped && motion.velocity() == 0);
    }
    {
        WristMotion motion(80, 10, 150);
        motion.serialSpeed(20, 0);
        advance(motion, 200, 20);
        motion.serialSpeed(-20, 201);
        motion.update(220);
        assert(motion.velocity() > 0 && motion.velocity() < 20);
        for (uint32_t t = 240; t <= 600; t += 20) {
            if (t % 100 == 0) motion.serialSpeed(-20, t);
            motion.update(t);
        }
        assert(motion.velocity() == -20);
    }
    {
        WristMotion horizontal(149.9f, 10, 150), vertical(50.1f, 50, 150);
        horizontal.serialSpeed(60, 0);
        vertical.serialSpeed(-60, 0);
        advance(horizontal, 1'000, 60);
        advance(vertical, 1'000, -60);
        assert(horizontal.position() == 150);
        assert(vertical.position() == 50);
    }
    {
        WristMotion motion(80, 10, 150);
        motion.serialSpeed(20, 0);
        motion.radioSpeed(-20, 20);
        motion.update(20);
        assert(motion.velocity() > 0);
        motion.serialSpeed(0, 40);
        motion.radioSpeed(-20, 60);
        motion.update(60);
        assert(motion.velocity() == 0);
        motion.radioSpeed(-20, 341);
        motion.update(341);
        motion.radioSpeed(-20, 361);
        motion.update(361);
        assert(motion.velocity() == 0 && motion.source() == WristMotion::SERIAL_CONTROL);
        motion.selectSource(WristMotion::RADIO_CONTROL, 400);
        assert(!motion.radioSpeed(-20, 400));
        assert(motion.radioSpeed(0, 400));
        assert(motion.radioSpeed(-20, 401));
        motion.update(421);
        assert(motion.velocity() < 0);
        assert(!motion.serialSpeed(20, 422));
    }
    {
        WristMotion motion(80, 10, 150);
        motion.selectSource(WristMotion::RADIO_CONTROL, 0);
        motion.radioSpeed(0, 0);
        motion.radioSpeed(20, 0);
        motion.update(20);
        motion.update(300);
        assert(motion.velocity() == 0);
        motion.selectSource(WristMotion::SERIAL_CONTROL, 310);
        assert(motion.serialPosition(120, 310));
        motion.update(330);
        assert(motion.position() == 120);
        motion.serialSpeed(-20, 340);
        motion.update(360);
        assert(motion.position() < 120 && motion.position() > 119);
    }
    {
        WristMotion motion(80, 10, 150);
        motion.begin(UINT32_MAX - 30);
        motion.serialSpeed(20, UINT32_MAX - 30);
        motion.update(10);
        assert(motion.position() > 80 && motion.position() < 81);
        motion.update(300);
        assert(motion.velocity() == 0);
    }
    {
        // Regression: a 200 ms delay previously produced a single 4-degree jump.
        WristMotion motion(80, 10, 150);
        assert(motion.startSerial(10, 20, 0));
        for (uint32_t t = 20; t <= 200; t += 20) {
            if (t % 100 == 0) assert(motion.keepalive(10, t));
            motion.update(t);
        }
        float before = motion.position();
        assert(!motion.keepalive(10, 400));
        assert(!motion.update(400));
        assert(motion.position() == before);
        assert(motion.fault() == WristMotion::TIMING);
        assert(motion.timingTrips() == 1 && motion.maxUpdateGap() == 200);
        assert(!motion.startSerial(10, 20, 401));
        assert(motion.startSerial(11, -20, 420));
        assert(!motion.startSerial(10, 20, 421));
        motion.update(440);
        assert(motion.position() < before && motion.position() > before - 0.1f);
        assert(motion.lastFault() == WristMotion::TIMING);
    }
    {
        WristMotion motion(80, 10, 150);
        motion.serialSpeed(20, 0);
        advance(motion, 200, 20);
        float before = motion.position();
        motion.update(240);
        assert(motion.position() - before < 0.401f);
        assert(motion.fault() == WristMotion::NONE);
    }
    {
        WristMotion motion(80, 10, 150);
        assert(motion.startSerial(1, 20, 0));
        for (uint32_t t = 20; t < 300; t += 20) motion.update(t);
        float before = motion.position();
        assert(!motion.keepalive(1, 300));
        assert(motion.fault() == WristMotion::WATCHDOG);
        assert(motion.watchdogTrips() == 1);
        assert(!motion.keepalive(1, 301));
        assert(!motion.startSerial(1, 20, 302));
        motion.radioSpeed(-20, 303);
        motion.update(320);
        assert(motion.source() == WristMotion::SERIAL_CONTROL && motion.position() == before);
        assert(motion.startSerial(2, 20, 340));
        assert(motion.endSerial(2, 341));
        assert(!motion.keepalive(2, 342));
        assert(!motion.update(360));
        assert(motion.position() == before);
    }
    {
        WristMotion motion(80, 10, 150);
        assert(motion.startSerial(32767, 20, 0));
        assert(motion.endSerial(32767, 1));
        assert(motion.startSerial(1, -20, 2));
        assert(!motion.endSerial(32767, 3));
        assert(!motion.startSerial(32767, 20, 4));
        assert(!motion.startSerial(1, 30, 5));
        assert(!motion.keepalive(0, 6));
        assert(motion.targetSpeed() == -20);
    }
    {
        // A delayed loop must not catch up with a large position jump.
        WristMotion motion(80, 10, 150);
        motion.serialSpeed(20, 0);
        motion.update(20);
        float before = motion.position();
        motion.serialSpeed(20, 1'000);
        motion.update(1'000);
        assert(motion.position() == before && motion.velocity() == 0);
    }
    std::cout << "PASS: wrist interpolation, heartbeat jitter, stop, watchdog, reversal, "
                 "limits, explicit sources, sessions/replays, bounded steps, legacy positions, "
                 "timer rollover and stalled loop\n";
}
