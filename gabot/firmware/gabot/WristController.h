#ifndef WRIST_CONTROLLER_H
#define WRIST_CONTROLLER_H

#include <Arduino.h>
#include <Servo.h>
#include "WristMotion.h"

struct WristServoCalibration {
    int pulseAt0Us;
    int pulseAt180Us;
    float initialPosition;
    float minimumPosition;
    float maximumPosition;
};

class WristController {
public:
    WristController(Servo& horizontal, Servo& vertical,
                    WristServoCalibration horizontalCalibration = {544, 2400, 80, 10, 150},
                    WristServoCalibration verticalCalibration = {544, 2400, 80, 50, 150})
        : m_horizontalServo(horizontal), m_verticalServo(vertical),
          m_horizontalCalibration(horizontalCalibration), m_verticalCalibration(verticalCalibration),
          m_horizontal(horizontalCalibration.initialPosition,
                       horizontalCalibration.minimumPosition, horizontalCalibration.maximumPosition),
          m_vertical(verticalCalibration.initialPosition,
                     verticalCalibration.minimumPosition, verticalCalibration.maximumPosition) {}

    void begin() {
        m_horizontal.begin(millis());
        m_vertical.begin(millis());
        write(m_horizontalServo, m_horizontal.position(), m_horizontalCalibration);
        write(m_verticalServo, m_vertical.position(), m_verticalCalibration);
    }
    bool serialSpeed(bool horizontal, int speed) {
        return axis(horizontal).serialSpeed(speed, millis());
    }
    void radioSpeed(bool horizontal, int speed) {
        axis(horizontal).radioSpeed(speed, millis());
    }
    bool serialPosition(bool horizontal, int position) {
        if (!axis(horizontal).serialPosition(position, millis())) return false;
        write(horizontal ? m_horizontalServo : m_verticalServo, position,
              horizontal ? m_horizontalCalibration : m_verticalCalibration);
        return true;
    }
    void selectSource(WristMotion::Source source) {
        m_horizontal.selectSource(source, millis());
        m_vertical.selectSource(source, millis());
    }
    bool start(bool horizontal, uint16_t session, int speed) {
        return axis(horizontal).startSerial(session, speed, millis());
    }
    bool keepalive(bool horizontal, uint16_t session) {
        return axis(horizontal).keepalive(session, millis());
    }
    bool end(bool horizontal, uint16_t session) {
        return axis(horizontal).endSerial(session, millis());
    }
    const __FlashStringHelper* rejection(bool horizontal) {
        const WristMotion& motion = axis(horizontal);
        if (motion.source() != WristMotion::SERIAL_CONTROL) return F("radio mode selected");
        if (motion.fault() == WristMotion::TIMING) return F("fault timing");
        if (motion.fault() == WristMotion::WATCHDOG) return F("fault watchdog");
        return F("inactive or invalid session");
    }
    void printStatus() {
        update();
        uint32_t now = millis();
        Serial.print(F("OK wrist status mode="));
        Serial.print(m_horizontal.source() == WristMotion::SERIAL_CONTROL ? F("serial") : F("radio"));
        printAxis('h', m_horizontal, m_horizontalCalibration, now);
        printAxis('v', m_vertical, m_verticalCalibration, now);
        Serial.println();
    }
    void update() {
        uint32_t now = millis();
        if (m_horizontal.update(now)) {
            write(m_horizontalServo, m_horizontal.position(), m_horizontalCalibration);
        }
        if (m_vertical.update(now)) {
            write(m_verticalServo, m_vertical.position(), m_verticalCalibration);
        }
    }

private:
    WristMotion& axis(bool horizontal) { return horizontal ? m_horizontal : m_vertical; }
    static int pulse(float position, const WristServoCalibration& calibration) {
        return calibration.pulseAt0Us +
            (int)(position * (calibration.pulseAt180Us - calibration.pulseAt0Us) / 180.0f + 0.5f);
    }
    static const __FlashStringHelper* faultName(WristMotion::Fault fault) {
        return fault == WristMotion::TIMING ? F("timing") :
               fault == WristMotion::WATCHDOG ? F("watchdog") : F("none");
    }
    static void field(char axis, const __FlashStringHelper* name) {
        Serial.print(' '); Serial.print(axis); Serial.print(name); Serial.print('=');
    }
    static void printAxis(char name, const WristMotion& motion,
                          const WristServoCalibration& calibration, uint32_t now) {
        field(name, F("Position")); Serial.print(motion.position(), 2);
        field(name, F("PulseUs")); Serial.print(pulse(motion.position(), calibration));
        field(name, F("Velocity")); Serial.print(motion.velocity(), 1);
        field(name, F("Target")); Serial.print(motion.targetSpeed());
        field(name, F("Fault")); Serial.print(faultName(motion.fault()));
        field(name, F("LastFault")); Serial.print(faultName(motion.lastFault()));
        field(name, F("Watchdogs")); Serial.print(motion.watchdogTrips());
        field(name, F("TimingTrips")); Serial.print(motion.timingTrips());
        field(name, F("MaxGapMs")); Serial.print(motion.maxUpdateGap());
        field(name, F("CommandAgeMs")); Serial.print(motion.commandAge(now));
        field(name, F("Session")); Serial.print(motion.session());
        field(name, F("Active")); Serial.print(motion.sessionActive());
        field(name, F("SourceSwitches")); Serial.print(motion.sourceSwitches());
    }
    static void write(Servo& servo, float position, const WristServoCalibration& calibration) {
        // Preserve the existing Servo.write() range; tune endpoints per physical servo.
        servo.writeMicroseconds(pulse(position, calibration));
    }
    Servo& m_horizontalServo;
    Servo& m_verticalServo;
    WristServoCalibration m_horizontalCalibration, m_verticalCalibration;
    WristMotion m_horizontal, m_vertical;
};

#endif
