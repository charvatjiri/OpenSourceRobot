#ifndef WRIST_MOTION_H
#define WRIST_MOTION_H

#include <stdint.h>

// Position integration is independent of Arduino so timing can be tested on a PC.
class WristMotion {
public:
    static const uint32_t UPDATE_MS = 20;
    static const uint32_t WATCHDOG_MS = 300;
    static const int MAX_SPEED = 60;

    WristMotion(float initial, float minimum, float maximum)
        : m_position(initial), m_minimum(minimum), m_maximum(maximum),
          m_velocity(0), m_target(0), m_lastUpdate(0), m_lastCommand(0),
          m_serialUntil(0), m_serialOwner(false) {}

    void begin(uint32_t now) { m_lastUpdate = now; }
    float position() const { return m_position; }
    float velocity() const { return m_velocity; }

    void serialSpeed(int speed, uint32_t now) {
        expire(now);
        if (!m_serialOwner) stop();
        if (m_target == 0 && m_velocity == 0 && speed != 0) m_lastUpdate = now;
        m_serialOwner = true;
        m_serialUntil = now;
        m_lastCommand = now;
        m_target = speed;
        if (speed == 0) stop();
    }

    void radioSpeed(int speed, uint32_t now) {
        expire(now);
        if (m_serialOwner) return;
        if (m_target == 0 && m_velocity == 0 && speed != 0) m_lastUpdate = now;
        m_lastCommand = now;
        m_target = speed;
        if (speed == 0) stop();
    }

    void serialPosition(int position, uint32_t now) {
        stop();
        m_position = position;
        m_serialOwner = true;
        m_serialUntil = now;
        m_lastCommand = now;
        m_lastUpdate = now;
    }

    bool update(uint32_t now) {
        expire(now);
        uint32_t elapsed = now - m_lastUpdate;
        if (elapsed < UPDATE_MS) return false;
        m_lastUpdate = now;
        // Never replay elapsed motion after a stalled main loop.
        if (elapsed > WATCHDOG_MS) { stop(); return false; }
        if (m_target == 0 && m_velocity == 0) return false;
        const float seconds = elapsed / 1000.0f;
        const float acceleration = 120.0f;
        const float change = acceleration * seconds;
        float previousVelocity = m_velocity;
        if (m_velocity < m_target) {
            m_velocity += change;
            if (m_velocity > m_target) m_velocity = m_target;
        } else if (m_velocity > m_target) {
            m_velocity -= change;
            if (m_velocity < m_target) m_velocity = m_target;
        }
        float delta = (previousVelocity + m_velocity) * 0.5f * seconds;
        float next = m_position + delta;
        if (delta > 0) {
            if (m_position >= m_maximum) { stop(); return false; }
            if (next >= m_maximum) { next = m_maximum; stop(); }
        } else if (delta < 0) {
            if (m_position <= m_minimum) { stop(); return false; }
            if (next <= m_minimum) { next = m_minimum; stop(); }
        }
        bool changed = next != m_position;
        m_position = next;
        return changed;
    }

private:
    void stop() { m_velocity = 0; m_target = 0; }
    void expire(uint32_t now) {
        if (now - m_lastCommand >= WATCHDOG_MS) stop();
        if (m_serialOwner && now - m_serialUntil >= WATCHDOG_MS) {
            m_serialOwner = false;
        }
    }
    float m_position, m_minimum, m_maximum, m_velocity, m_target;
    uint32_t m_lastUpdate, m_lastCommand, m_serialUntil;
    bool m_serialOwner;
};

#endif
