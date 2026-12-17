# GABOT Firmware

Firmware for the GABOT robot arm on wheels, running on **Arduino Mega**.

## Overview

GABOT is a mobile robot with a shoulder arm, wrist servos, and finger gripper, controlled wirelessly via an NRF24L01 radio module or locally via the serial line (115200 baud).

### Modules

| Module                 | Description                                           |
|------------------------|-------------------------------------------------------|
| `gabot.ino`            | Main sketch — setup, radio loop, motor control        |
| `Radio`                | NRF24L01 radio communication (channel 120, 1 Mbps)    |
| `Fingers`              | H-bridge finger gripper with overcurrent & timeout    |
| `SerialCommand`        | Serial line command parser                            |
| `WristController` / `WristMotion` | Shared servo output, interpolation and wrist watchdog |
| `AngleSensor`          | AS5600 magnetic encoder for shoulder angle limits     |
| `OvercurrentProtection`| Current monitoring for L, R, UD, WE motors (0.5 A)   |
| `BatteryMonitor`       | Battery voltage check (low < 10 V)                    |

### Safety Features

- **Overcurrent protection** — motors L, R, UD, WE are stopped for 2 s when current exceeds 0.5 A for more than 400 ms.
- **Shoulder angle limits** — AS5600 sensor stops shoulder at ±200° (raw ±2000).
- **Finger timeout** — grab/release motor stops automatically after 3.3 s.
- **Finger overcurrent** — finger motor stops on two consecutive overcurrent readings.
- **Battery monitoring** — long beep on startup if battery is below 10 V.
- **Radio watchdog** — short beep and radio restart if no signal for ~0.5 s.
- **WDT** — 120 ms hardware watchdog resets the board on firmware hang.

---

## Radio Controller

The robot receives 2-byte packets from an NRF24L01 transmitter:

| Byte 0 (low nibble) | Byte 1         | Function                                      |
|----------------------|----------------|-----------------------------------------------|
| `0`                  | -127 … +127    | **Wrist rotate** (servo C) — left / right     |
| `1`                  | -127 … +127    | **Wrist tilt** (servo H) — down / up          |
| `2`                  | -127 … +127    | **Shoulder horizontal** (East / West)         |
| `3`                  | -127 … +127    | **Shoulder vertical** (Up / Down)             |
| `4`                  | -127 … +127    | **Drive left/right** (turning)                |
| `5`                  | -127 … +127    | **Drive forward/back**                        |
| `10`                 | 0 or 1         | **Grab** — 0 = grab ON, 1 = grab OFF         |
| `11`                 | 0 or 1         | **Release** — 0 = release ON, 1 = release OFF|
| `0x55` / `0x55`      | —              | **Heartbeat** (radio watchdog keep-alive)     |

Elements 7, 8, 9 are received but currently unused.

### Wrist Servo Behavior

Wrist servos (C and H) use one shared motion controller for radio and serial.
Speed mode updates fractional positions every 20 ms, ramps velocity at 120 degrees/s²,
and writes microsecond pulses. Speed 0 stops position changes immediately.
Horizontal speed-mode limits are 10–150 degrees; vertical limits are 50–150 degrees.
The serial speed limit is ±60 degrees/s. Radio input is mapped to the same controller.

Refresh speed commands every 100 ms. Without a refresh for 300 ms, movement stops.
The boot mode is `serial`. Select `wrist mode radio` explicitly to use the radio;
`wrist mode serial` switches back. Both mode commands stop both axes and reset
their sessions. A timeout never changes the selected source. Radio movement
requires neutral input first, including after a radio connection loss.

Each servo update integrates at most 20 ms of motion. A moving-axis update gap
above 60 ms stops that axis and latches a `timing` fault rather than making up
missed motion as one large jump. A heartbeat gap of 300 ms latches a `watchdog`
fault. Late keepalives cannot resume a faulted or stopped session.

For interactive controls use a fresh session per button press:

```text
wrist mode serial
wrist horizontal start 1 20
wrist horizontal keepalive 1
wrist horizontal stop 1
get wrist status
```

Send `keepalive` every 100 ms while held. Session IDs are 1–32767, increase on
each new press and wrap to 1 after 32767. Replayed/out-of-order STARTs and stale
session STOPs are rejected. Only a fresh START (new physical press) may recover
after a fault. Legacy `speed` commands remain available, but a nonzero legacy
speed cannot restart after a fault until an explicit speed 0, mode selection or
position command rearms it. Speed 0 remains an emergency stop in either mode.

`WristServoCalibration` in `WristController.h` defines pulse endpoints, initial
position and speed-mode limits for each axis. Defaults preserve the Arduino
Servo library's 544–2400 µs mapping; physical endpoints still require measurement.
Both axes start at 80 degrees. Legacy position commands remain immediate and
retain the 0–180 protocol range; they also cancel velocity mode on that axis.

### Drive Mixing

The drive joystick (elements 4 and 5) uses differential mixing with smooth acceleration (value changes by 1 per loop). The left motor gets `v + h` and the right motor gets `v - h`.

---

## Serial Line Commands

Connect at **115200 baud**, commands are terminated by `\n` or `\r`.

| Command                        | Description                              | Response          |
|--------------------------------|------------------------------------------|-------------------|
| `get version` / `version`      | Returns firmware version                 | `3.1.6`           |
| `grab <0-255>`                 | Activate finger grab (0 = ON)            | `OK grab <value>` |
| `release <0-255>`              | Activate finger release (0 = ON)         | `OK release <value>` |
| `motor f <position>`           | Disabled: D9 is reserved for the right wheel | `ERR: motor f disabled` |
| `wrist horizontal <position>`  | Set wrist rotate servo C position (degrees)  | `OK motor <pos>`  |
| `wrist vertical <position>`    | Set wrist tilt servo H position (degrees)    | `OK motor <pos>`  |
| `wrist horizontal speed <-60..60>` | Wrist rotate speed in degrees/s; 0 stops | `OK wrist horizontal speed <value>` |
| `wrist vertical speed <-60..60>` | Wrist tilt speed in degrees/s; 0 stops | `OK wrist vertical speed <value>` |
| `wrist mode serial` / `wrist mode radio` | Stop both axes and select a fixed source | `OK wrist mode <source>` |
| `wrist <axis> start <id> <speed>` | Start a new velocity session | `OK wrist <axis> start <id> <speed>` |
| `wrist <axis> keepalive <id>` | Refresh an active session without restarting it | `OK wrist <axis> keepalive <id>` |
| `wrist <axis> stop <id>` | Stop only the matching session | `OK wrist <axis> stop <id>` |
| `get wrist status` | One-line diagnostic snapshot | `OK wrist status mode=...` |
| `shoulder horizontal <-255…255>` | Drive shoulder East (+) / West (-) by speed | `OK shoulder horizontal <speed>` |
| `shoulder vertical <-255…255>`   | Drive shoulder Up (+) / Down (-) by speed   | `OK shoulder vertical <speed>`   |

Commands are case-insensitive. Unknown commands return `ERR: unknown command: <cmd>`.
Commands must be printable ASCII, contain at most 96 characters, and use strict integer arguments.

Wrist diagnostics contain `h`/`v` fields: `Position`, `PulseUs`, `Velocity`,
`Target`, `Fault`, `LastFault`, `Watchdogs`, `TimingTrips`, `MaxGapMs`,
`CommandAgeMs`, `Session`, `Active` and `SourceSwitches`. Positions and pulses
are commanded values, not measured shaft position or waveform. Counters survive
fault recovery until MCU reset. Query status on demand, not on every heartbeat.

### Examples

```
get version
grab 0
release 0
wrist horizontal 90
wrist vertical 45
motor f 120
shoulder horizontal 100
shoulder horizontal 0
shoulder vertical -80
shoulder vertical 0
```

> **Note:** Shoulder commands set a continuous speed, not a position. Send `0` to stop.

---

## Startup Sequence

1. Serial prints `RESET`.
2. All motor pins set LOW, wrist servos attached (pins 10, 11), both wrists set to 80°.
3. Radio, angle sensor, overcurrent, battery, and finger modules initialized.
4. Battery voltage measured — long beep if below 10 V, short beep otherwise.
5. Serial prints `ready` and the measured battery voltage.

## Motion Tests

Run the native timing/limits/watchdog tests from the repository root:

```bash
bash tests/firmware_native/run_tests.sh
```

These compile the actual `WristMotion` core with a host C++ compiler, without
Arduino hardware. USB integration tests in `tests/firmware/test_wrist_speed.py`
exercise both directions on one servo at a time and always send speed 0.
They require firmware 3.1.5 and move real hardware; the native tests do not.

For deployment, flash firmware 3.1.6 first, then use GabotPcClient 0.1.10 and
GabotApp 0.8.11. The Android app's stop/fail-stop sequences include both wrist
velocity stop commands. No firmware upload is performed by the test scripts.

## Hardware

- **Board:** Arduino Mega
- **Radio:** NRF24L01 (CE=49, CS=48, 3.3 V)
- **Angle sensor:** AS5600 (I2C, direction pin 4)
- **Charge voltage:** 12–12.6 V only
