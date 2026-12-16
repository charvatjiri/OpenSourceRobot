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
    void serialSpeed(bool horizontal, int speed) {
        axis(horizontal).serialSpeed(speed, millis());
    }
    void radioSpeed(bool horizontal, int speed) {
        axis(horizontal).radioSpeed(speed, millis());
    }
    void serialPosition(bool horizontal, int position) {
        axis(horizontal).serialPosition(position, millis());
        write(horizontal ? m_horizontalServo : m_verticalServo, position,
              horizontal ? m_horizontalCalibration : m_verticalCalibration);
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
    static void write(Servo& servo, float position, const WristServoCalibration& calibration) {
        // Preserve the existing Servo.write() range; tune endpoints per physical servo.
        servo.writeMicroseconds(calibration.pulseAt0Us +
            (int)(position * (calibration.pulseAt180Us - calibration.pulseAt0Us) / 180.0f + 0.5f));
    }
    Servo& m_horizontalServo;
    Servo& m_verticalServo;
    WristServoCalibration m_horizontalCalibration, m_verticalCalibration;
    WristMotion m_horizontal, m_vertical;
};

#endif
