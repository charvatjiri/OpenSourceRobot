#ifndef SERIAL_COMMAND_H
#define SERIAL_COMMAND_H

#include <Arduino.h>
#include <Servo.h>

class Fingers;
class Servo;
class WristController;

typedef enum {
    SerialCmd_None = 0,
    SerialCmd_Success = 1,
    SerialCmd_Error = 2,
} SerialCmdResult;

class SerialCommand
{
public:
    static const size_t MAX_COMMAND_LENGTH = 96;

    SerialCommand(Fingers& fingers, int verMajor, int verMinor, int verMicro);
    ~SerialCommand();

    void setMotorF(Servo& f) { m_motorF = &f; }
    void setShoulderPins(byte lE, byte hE, byte lW, byte hW,
                         byte lU, byte hU, byte lD, byte hD);
    void setWheelElements(char* elementRL, char* elementFB);
    void setWristController(WristController& wrist) { m_wrist = &wrist; }

    int Process();

private:

    int processCommand(String cmd);
    int cmdGetVersion();
    int cmdGrab(String args);
    int cmdRelease(String args);
    int cmdMotorPos(Servo& motor, int position);
    int cmdWrist(String args, bool horizontal);
    int cmdShoulderHorizontal(String args);
    int cmdShoulderVertical(String args);
    int cmdWheelsRL(String args);
    int cmdWheelsFB(String args);
    bool parseInteger(const String& args, int& value);

    Fingers& m_fingers;
    WristController* m_wrist;
    Servo* m_motorF;

    byte m_motLE, m_motHE, m_motLW, m_motHW;
    byte m_motLU, m_motHU, m_motLD, m_motHD;

    char* m_elementRL;
    char* m_elementFB;

    String m_buffer;
    bool m_discardInput;
    int m_verMajor;
    int m_verMinor;
    int m_verMicro;
};

#endif
