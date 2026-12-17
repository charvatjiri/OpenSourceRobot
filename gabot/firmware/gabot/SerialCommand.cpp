#include "SerialCommand.h"
#include "Fingers.h"
#include "WristController.h"
#include <limits.h>
#include <stdlib.h>

SerialCommand::SerialCommand(Fingers& fingers, int verMajor, int verMinor, int verMicro)
    : m_fingers(fingers)
    , m_wrist(nullptr)
    , m_motorF(nullptr)
    , m_motLE(0), m_motHE(0), m_motLW(0), m_motHW(0)
    , m_motLU(0), m_motHU(0), m_motLD(0), m_motHD(0)
    , m_elementRL(nullptr)
    , m_elementFB(nullptr)
    , m_buffer("")
    , m_discardInput(false)
    , m_verMajor(verMajor)
    , m_verMinor(verMinor)
    , m_verMicro(verMicro)
{
    m_buffer.reserve(MAX_COMMAND_LENGTH);
}

SerialCommand::~SerialCommand()
{
}

void SerialCommand::setShoulderPins(byte lE, byte hE, byte lW, byte hW,
                                     byte lU, byte hU, byte lD, byte hD)
{
    m_motLE = lE; m_motHE = hE; m_motLW = lW; m_motHW = hW;
    m_motLU = lU; m_motHU = hU; m_motLD = lD; m_motHD = hD;
}

void SerialCommand::setWheelElements(char* elementRL, char* elementFB)
{
    m_elementRL = elementRL;
    m_elementFB = elementFB;
}

int SerialCommand::Process()
{
    int returnVal = SerialCmd_None;
    while (Serial.available() > 0) {
        char c = Serial.read();
        if (c == '\n' || c == '\r') {
            if (m_discardInput) {
                m_discardInput = false;
                m_buffer = "";
            } else if (m_buffer.length() > 0) {
                returnVal = processCommand(m_buffer);
                m_buffer = "";
            }
        } else if (m_discardInput) {
            continue;
        } else if (c < 0x20 || c > 0x7e) {
            Serial.println(F("ERR: command contains invalid character"));
            m_buffer = "";
            m_discardInput = true;
            returnVal = SerialCmd_Error;
        } else if (m_buffer.length() >= MAX_COMMAND_LENGTH) {
            Serial.println(F("ERR: command too long"));
            m_buffer = "";
            m_discardInput = true;
            returnVal = SerialCmd_Error;
        } else {
            m_buffer += c;
        }
    }
    return returnVal;
}

int SerialCommand::processCommand(String cmd)
{
    cmd.trim();

    if (cmd.length() == 0) {
        return SerialCmd_None;
    }

    String normalized = cmd;
    normalized.toLowerCase();

    int returnVal = SerialCmd_None;
    if (normalized == "get version" || normalized == "version") {
        returnVal = cmdGetVersion();
    }
    else if (normalized == "get wrist status") {
        if (!m_wrist) return SerialCmd_Error;
        m_wrist->printStatus();
        returnVal = SerialCmd_Success;
    }
    else if (normalized == "wrist mode serial" || normalized == "wrist mode radio") {
        if (!m_wrist) return SerialCmd_Error;
        bool serialMode = normalized == "wrist mode serial";
        m_wrist->selectSource(serialMode ? WristMotion::SERIAL_CONTROL : WristMotion::RADIO_CONTROL);
        Serial.println(serialMode ? F("OK wrist mode serial") : F("OK wrist mode radio"));
        returnVal = SerialCmd_Success;
    }
    else if (normalized.startsWith("grab ")) {
        returnVal = cmdGrab(cmd.substring(5));
    }
    else if (normalized.startsWith("release ")) {
        returnVal = cmdRelease(cmd.substring(8));
    }
    else if (normalized.startsWith("wrist horizontal ")) {
        returnVal = cmdWrist(cmd.substring(17), true);
    }
    else if (normalized.startsWith("wrist vertical ")) {
        returnVal = cmdWrist(cmd.substring(15), false);
    }
    else if (normalized.startsWith("motor f ")) {
        if (!m_motorF) {
            Serial.println(F("ERR: motor f disabled"));
            return SerialCmd_Error;
        }
        int position;
        if (!parseInteger(cmd.substring(8), position)) {
            Serial.println(F("ERR: invalid motor f value"));
            return SerialCmd_Error;
        }
        returnVal = cmdMotorPos(*m_motorF, position);
    }
    else if (normalized.startsWith("shoulder horizontal ")) {
        returnVal = cmdShoulderHorizontal(cmd.substring(20));
    }
    else if (normalized.startsWith("shoulder vertical ")) {
        returnVal = cmdShoulderVertical(cmd.substring(18));
    }
    else if (normalized.startsWith("wheels rl ")) {
        returnVal = cmdWheelsRL(cmd.substring(10));
    }
    else if (normalized.startsWith("wheels fb ")) {
        returnVal = cmdWheelsFB(cmd.substring(10));
    }
    else {
        returnVal = SerialCmd_Error;
        Serial.print("ERR: unknown command: ");
        Serial.println(cmd);
    }
    return returnVal;
}

int SerialCommand::cmdGetVersion()
{
    Serial.println("OK get version");
    Serial.print(m_verMajor);
    Serial.print(".");
    Serial.print(m_verMinor);
    Serial.print(".");
    Serial.println(m_verMicro);
    return SerialCmd_Success;
}

int SerialCommand::cmdGrab(String args)
{
    int value;
    if (!parseInteger(args, value)) {
        Serial.println(F("ERR: invalid grab value"));
        return SerialCmd_Error;
    }
    if (value >= 0 && value <= 255) {
        m_fingers.DoGrab((byte)value);
        Serial.print("OK grab ");
        Serial.println(value);
        return SerialCmd_Success;
    } else {
        Serial.println("ERR: grab value out of range");
        return SerialCmd_Error;
    }
}

int SerialCommand::cmdRelease(String args)
{
    int value;
    if (!parseInteger(args, value)) {
        Serial.println(F("ERR: invalid release value"));
        return SerialCmd_Error;
    }
    if (value >= 0 && value <= 255) {
        m_fingers.DoRelease((byte)value);
        Serial.print("OK release ");
        Serial.println(value);
        return SerialCmd_Success;
    } else {
        Serial.println(F("ERR: release value out of range"));
        return SerialCmd_Error;
    }
}

int SerialCommand::cmdWrist(String args, bool horizontal)
{
    args.trim();
    String normalized = args;
    normalized.toLowerCase();
    if (normalized.startsWith("start ") || normalized.startsWith("keepalive ") ||
        normalized.startsWith("stop ")) {
        bool start = normalized.startsWith("start ");
        bool keepalive = normalized.startsWith("keepalive ");
        String body = normalized.substring(start ? 6 : keepalive ? 10 : 5);
        body.trim();
        int separator = body.indexOf(' ');
        int session, speed = 0;
        bool valid = m_wrist && parseInteger(start ? body.substring(0, separator) : body, session);
        if (start) valid = separator > 0 && valid && parseInteger(body.substring(separator + 1), speed)
            && speed != 0 && speed >= -WristMotion::MAX_SPEED && speed <= WristMotion::MAX_SPEED;
        if (!valid || session <= 0) {
            Serial.println(F("ERR: invalid wrist session command"));
            return SerialCmd_Error;
        }
        bool accepted = start ? m_wrist->start(horizontal, session, speed) :
            keepalive ? m_wrist->keepalive(horizontal, session) : m_wrist->end(horizontal, session);
        if (!accepted) {
            Serial.print(horizontal ? F("ERR: wrist horizontal ") : F("ERR: wrist vertical "));
            Serial.println(m_wrist->rejection(horizontal));
            return SerialCmd_Error;
        }
        Serial.print(horizontal ? F("OK wrist horizontal ") : F("OK wrist vertical "));
        Serial.print(start ? F("start ") : keepalive ? F("keepalive ") : F("stop "));
        Serial.print(session);
        if (start) { Serial.print(' '); Serial.print(speed); }
        Serial.println();
        return SerialCmd_Success;
    }
    bool speedMode = normalized.startsWith("speed ");
    int value;
    if (!m_wrist || !parseInteger(speedMode ? args.substring(6) : args, value)) {
        Serial.println(F("ERR: invalid wrist value"));
        return SerialCmd_Error;
    }
    if (speedMode) {
        if (value < -WristMotion::MAX_SPEED || value > WristMotion::MAX_SPEED) {
            Serial.println(F("ERR: wrist speed out of range (-60..60)"));
            return SerialCmd_Error;
        }
        if (!m_wrist->serialSpeed(horizontal, value)) {
            Serial.print(horizontal ? F("ERR: wrist horizontal ") : F("ERR: wrist vertical "));
            Serial.println(m_wrist->rejection(horizontal));
            return SerialCmd_Error;
        }
        Serial.print(horizontal ? F("OK wrist horizontal speed ") : F("OK wrist vertical speed "));
    } else {
        if (value < 0 || value > 180) {
            Serial.println(F("ERR: motor position out of range (0..180)"));
            return SerialCmd_Error;
        }
        if (!m_wrist->serialPosition(horizontal, value)) {
            Serial.println(F("ERR: wrist radio mode selected"));
            return SerialCmd_Error;
        }
        Serial.print(F("OK motor "));
    }
    Serial.println(value);
    return SerialCmd_Success;
}

int SerialCommand::cmdMotorPos(Servo& motor, int position)
{
    if (position < 0 || position > 180) {
        Serial.println(F("ERR: motor position out of range (0..180)"));
        return SerialCmd_Error;
    }
    motor.write(position);
    Serial.print("OK motor ");
    Serial.println(position);
    return SerialCmd_Success;
}

int SerialCommand::cmdShoulderHorizontal(String args)
{
    int speed;
    if (!parseInteger(args, speed)) {
        Serial.println(F("ERR: invalid shoulder horizontal value"));
        return SerialCmd_Error;
    }
    if (speed < -255 || speed > 255) {
        Serial.println("ERR: shoulder horizontal value out of range (-255..255)");
        return SerialCmd_Error;
    }
    if (speed > 0) {
        digitalWrite(m_motHW, LOW);
        analogWrite(m_motLW, 0);
        digitalWrite(m_motHE, HIGH);
        analogWrite(m_motLE, speed);
    } else if (speed < 0) {
        digitalWrite(m_motHE, LOW);
        analogWrite(m_motLE, 0);
        digitalWrite(m_motHW, HIGH);
        analogWrite(m_motLW, -speed);
    } else {
        digitalWrite(m_motHE, LOW);
        analogWrite(m_motLE, 0);
        digitalWrite(m_motHW, LOW);
        analogWrite(m_motLW, 0);
    }
    Serial.print("OK shoulder horizontal ");
    Serial.println(speed);
    return SerialCmd_Success;
}

int SerialCommand::cmdShoulderVertical(String args)
{
    int speed;
    if (!parseInteger(args, speed)) {
        Serial.println(F("ERR: invalid shoulder vertical value"));
        return SerialCmd_Error;
    }
    if (speed < -255 || speed > 255) {
        Serial.println("ERR: shoulder vertical value out of range (-255..255)");
        return SerialCmd_Error;
    }
    if (speed > 0) {
        digitalWrite(m_motHD, LOW);
        analogWrite(m_motLD, 0);
        digitalWrite(m_motHU, HIGH);
        analogWrite(m_motLU, speed);
    } else if (speed < 0) {
        digitalWrite(m_motHU, LOW);
        analogWrite(m_motLU, 0);
        digitalWrite(m_motHD, HIGH);
        analogWrite(m_motLD, -speed);
    } else {
        digitalWrite(m_motHU, LOW);
        analogWrite(m_motLU, 0);
        digitalWrite(m_motHD, LOW);
        analogWrite(m_motLD, 0);
    }
    Serial.print("OK shoulder vertical ");
    Serial.println(speed);
    return SerialCmd_Success;
}

int SerialCommand::cmdWheelsRL(String args)
{
    int speed;
    if (!parseInteger(args, speed)) {
        Serial.println(F("ERR: invalid wheels rl value"));
        return SerialCmd_Error;
    }
    if (speed < -127 || speed > 127) {
        Serial.println("ERR: wheels rl value out of range (-127..127)");
        return SerialCmd_Error;
    }
    if (!m_elementRL) {
        Serial.println(F("ERR: wheels rl control is unavailable"));
        return SerialCmd_Error;
    }
    *m_elementRL = (char)speed;
    Serial.print("OK wheels rl ");
    Serial.println(speed);
    return SerialCmd_Success;
}

int SerialCommand::cmdWheelsFB(String args)
{
    int speed;
    if (!parseInteger(args, speed)) {
        Serial.println(F("ERR: invalid wheels fb value"));
        return SerialCmd_Error;
    }
    if (speed < -127 || speed > 127) {
        Serial.println("ERR: wheels fb value out of range (-127..127)");
        return SerialCmd_Error;
    }
    if (!m_elementFB) {
        Serial.println(F("ERR: wheels fb control is unavailable"));
        return SerialCmd_Error;
    }
    *m_elementFB = (char)speed;
    Serial.print("OK wheels fb ");
    Serial.println(speed);
    return SerialCmd_Success;
}

bool SerialCommand::parseInteger(const String& args, int& value)
{
    String input = args;
    input.trim();
    if (input.length() == 0) {
        return false;
    }

    const char* start = input.c_str();
    char* end = nullptr;
    long parsed = strtol(start, &end, 10);
    if (end == start || *end != '\0' || parsed < INT_MIN || parsed > INT_MAX) {
        return false;
    }

    value = (int)parsed;
    return true;
}
