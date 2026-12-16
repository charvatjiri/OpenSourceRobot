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
        assert(motion.velocity() < 0);
    }
    {
        WristMotion motion(80, 10, 150);
        motion.radioSpeed(20, 0);
        motion.update(20);
        motion.update(300);
        assert(motion.velocity() == 0);
        motion.serialPosition(120, 310);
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
                 "limits, radio priority, legacy positions, timer rollover and stalled loop\n";
}
