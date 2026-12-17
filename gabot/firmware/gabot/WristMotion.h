#ifndef WRIST_MOTION_H
#define WRIST_MOTION_H

#include <stdint.h>

// Position integration is independent of Arduino and uses bounded, non-catch-up steps.
class WristMotion {
public:
    enum Source { SERIAL_CONTROL, RADIO_CONTROL };
    enum Fault { NONE, WATCHDOG, TIMING };
    static const uint32_t UPDATE_MS = 20;
    static const uint32_t MAX_UPDATE_GAP_MS = 60;
    static const uint32_t WATCHDOG_MS = 300;
    static const int MAX_SPEED = 60;

    WristMotion(float initial, float minimum, float maximum)
        : m_position(initial), m_minimum(minimum), m_maximum(maximum),
          m_velocity(0), m_target(0), m_lastUpdate(0), m_lastCommand(0),
          m_source(SERIAL_CONTROL), m_fault(NONE), m_lastFault(NONE), m_session(0), m_sessionActive(false),
          m_radioNeedsNeutral(true), m_watchdogTrips(0), m_timingTrips(0),
          m_maxUpdateGap(0), m_sourceSwitches(0) {}

    void begin(uint32_t now) { m_lastUpdate = now; m_lastCommand = now; }
    float position() const { return m_position; }
    float velocity() const { return m_velocity; }
    int targetSpeed() const { return m_target; }
    Source source() const { return m_source; }
    Fault fault() const { return m_fault; }
    Fault lastFault() const { return m_lastFault; }
    uint16_t session() const { return m_session; }
    bool sessionActive() const { return m_sessionActive; }
    uint32_t commandAge(uint32_t now) const { return now - m_lastCommand; }
    uint32_t watchdogTrips() const { return m_watchdogTrips; }
    uint32_t timingTrips() const { return m_timingTrips; }
    uint32_t maxUpdateGap() const { return m_maxUpdateGap; }
    uint32_t sourceSwitches() const { return m_sourceSwitches; }

    void selectSource(Source source, uint32_t now) {
        if (source != m_source) ++m_sourceSwitches;
        stop();
        m_source = source;
        m_fault = NONE;
        m_session = 0;
        m_radioNeedsNeutral = true;
        m_lastUpdate = m_lastCommand = now;
    }

    bool startSerial(uint16_t session, int speed, uint32_t now) {
        check(now);
        if (m_source != SERIAL_CONTROL || session == 0 || session > 32767 || speed == 0 || !validSpeed(speed)) {
            return false;
        }
        // A replayed START cannot revive an expired session or change its direction.
        if (m_session != 0) {
            int32_t distance = (int32_t)session - m_session;
            if (distance < 0) distance += 32767;
            if (distance == 0 || distance > 16383) return false;
        }
        if (!moving()) m_lastUpdate = now;
        m_fault = NONE;
        m_session = session;
        m_sessionActive = true;
        m_lastCommand = now;
        m_target = speed;
        return true;
    }

    bool keepalive(uint16_t session, uint32_t now) {
        check(now);
        if (m_source != SERIAL_CONTROL || !m_sessionActive || session != m_session || m_fault != NONE) {
            return false;
        }
        m_lastCommand = now;
        return true;
    }

    bool endSerial(uint16_t session, uint32_t now) {
        check(now);
        if (m_source != SERIAL_CONTROL || session == 0 || session != m_session) return false;
        stop();
        m_lastCommand = now;
        return true;
    }

    bool serialSpeed(int speed, uint32_t now) {
        check(now);
        if (!validSpeed(speed)) return false;
        if (speed == 0) {
            stop();
            m_fault = NONE;
            m_radioNeedsNeutral = true;
            m_lastCommand = now;
            return true;
        }
        // Legacy speed commands cannot restart a faulted motion or overwrite a session.
        if (m_source != SERIAL_CONTROL || m_fault != NONE || m_sessionActive) return false;
        if (!moving()) m_lastUpdate = now;
        m_target = speed;
        m_lastCommand = now;
        return true;
    }

    bool radioSpeed(int speed, uint32_t now) {
        check(now);
        if (m_source != RADIO_CONTROL || !validSpeed(speed)) return false;
        if (speed == 0) {
            stop();
            m_fault = NONE;
            m_radioNeedsNeutral = false;
        } else {
            if (m_fault != NONE || m_radioNeedsNeutral) return false;
            if (!moving()) m_lastUpdate = now;
            m_target = speed;
        }
        m_lastCommand = now;
        return true;
    }

    bool serialPosition(int position, uint32_t now) {
        check(now);
        if (m_source != SERIAL_CONTROL || position < 0 || position > 180) return false;
        stop();
        m_position = position;
        m_fault = NONE;
        m_lastCommand = m_lastUpdate = now;
        return true;
    }

    bool update(uint32_t now) {
        check(now);
        if (now - m_lastUpdate < UPDATE_MS) return false;
        m_lastUpdate = now;
        if (m_fault != NONE || !moving()) return false;
        // Never integrate a delayed loop's entire elapsed time into one servo jump.
        const float seconds = UPDATE_MS / 1000.0f;
        const float change = 120.0f * seconds;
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
            if (m_position >= m_maximum) { haltAtLimit(); return false; }
            if (next >= m_maximum) { next = m_maximum; haltAtLimit(); }
        } else if (delta < 0) {
            if (m_position <= m_minimum) { haltAtLimit(); return false; }
            if (next <= m_minimum) { next = m_minimum; haltAtLimit(); }
        }
        bool changed = next != m_position;
        m_position = next;
        return changed;
    }

private:
    static bool validSpeed(int speed) { return speed >= -MAX_SPEED && speed <= MAX_SPEED; }
    bool moving() const { return m_target != 0 || m_velocity != 0; }
    void haltAtLimit() { m_velocity = 0; m_target = 0; }
    void stop() { haltAtLimit(); m_sessionActive = false; }
    void trip(Fault fault) {
        stop();
        m_fault = fault;
        m_lastFault = fault;
        m_radioNeedsNeutral = true;
        if (fault == WATCHDOG) ++m_watchdogTrips;
        if (fault == TIMING) ++m_timingTrips;
    }
    void check(uint32_t now) {
        if (moving()) {
            uint32_t gap = now - m_lastUpdate;
            if (gap > m_maxUpdateGap) m_maxUpdateGap = gap;
        }
        if (m_fault != NONE) return;
        if ((moving() || m_sessionActive) && now - m_lastCommand >= WATCHDOG_MS) {
            trip(WATCHDOG);
        } else if (moving() && now - m_lastUpdate > MAX_UPDATE_GAP_MS) {
            trip(TIMING);
        }
    }

    float m_position, m_minimum, m_maximum, m_velocity;
    int m_target;
    uint32_t m_lastUpdate, m_lastCommand;
    Source m_source;
    Fault m_fault, m_lastFault;
    uint16_t m_session;
    bool m_sessionActive, m_radioNeedsNeutral;
    uint32_t m_watchdogTrips, m_timingTrips, m_maxUpdateGap, m_sourceSwitches;
};

#endif
