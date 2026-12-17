import time

import pytest


@pytest.mark.parametrize("speed", [20, -20])
def test_wrist_horizontal_speed_pulse(wrist_horizontal_servo, speed) -> None:
    session = wrist_horizontal_servo
    try:
        session.expect_command(
            f"wrist horizontal speed {speed}",
            f"OK wrist horizontal speed {speed}",
            f"Moving wrist horizontal at {speed} degrees/s for 0.15 s",
        )
        time.sleep(0.15)
    finally:
        session.expect_command(
            "wrist horizontal speed 0", "OK wrist horizontal speed 0",
            "Stopping wrist horizontal speed movement",
        )


@pytest.mark.parametrize("speed", [20, -20])
def test_wrist_vertical_speed_pulse(wrist_vertical_servo, speed) -> None:
    session = wrist_vertical_servo
    try:
        session.expect_command(
            f"wrist vertical speed {speed}", f"OK wrist vertical speed {speed}",
            f"Moving wrist vertical at {speed} degrees/s for 0.15 s",
        )
        time.sleep(0.15)
    finally:
        session.expect_command(
            "wrist vertical speed 0", "OK wrist vertical speed 0",
            "Stopping wrist vertical speed movement",
        )


@pytest.mark.parametrize("command", [
    "wrist horizontal speed 61", "wrist vertical speed -61",
    "wrist horizontal speed 1.5", "wrist vertical speed xyz",
])
def test_invalid_wrist_speed_is_rejected(serial_session, command) -> None:
    response = serial_session.command(command, predicate=lambda line: line.startswith("ERR:"))
    assert response.startswith("ERR:")


def test_wrist_diagnostics_are_available(serial_session) -> None:
    response = serial_session.command(
        "get wrist status", predicate=lambda line: line.startswith("OK wrist status ")
    )
    fields = dict(field.split("=", 1) for field in response.split()[3:])
    assert fields["mode"] in {"serial", "radio"}
    for axis in ("h", "v"):
        assert axis + "Position" in fields
        assert axis + "PulseUs" in fields
        assert fields[axis + "Fault"] in {"none", "timing", "watchdog"}
        assert int(fields[axis + "Watchdogs"]) >= 0
        assert int(fields[axis + "TimingTrips"]) >= 0
        assert int(fields[axis + "MaxGapMs"]) >= 0


def test_wrist_horizontal_session_pulse(wrist_horizontal_servo) -> None:
    session = wrist_horizontal_servo
    session.expect_command("wrist mode serial", "OK wrist mode serial", "Selecting serial wrist mode")
    try:
        session.expect_command("wrist horizontal start 1 20", "OK wrist horizontal start 1 20",
                               "Starting horizontal wrist session at 20 degrees/s")
        time.sleep(0.1)
        session.expect_command("wrist horizontal keepalive 1", "OK wrist horizontal keepalive 1",
                               "Refreshing horizontal wrist session")
    finally:
        session.expect_command("wrist horizontal speed 0", "OK wrist horizontal speed 0",
                               "Stopping horizontal wrist")
    response = session.command("wrist horizontal keepalive 1", predicate=lambda line: line.startswith("ERR:"))
    assert response.startswith("ERR: wrist horizontal ")


@pytest.mark.parametrize("command", [
    "wrist horizontal start 0 20", "wrist vertical start 32768 20",
    "wrist horizontal start 1 0", "wrist vertical start 1 61",
    "wrist horizontal keepalive xyz", "wrist vertical stop -1",
])
def test_invalid_wrist_session_is_rejected(serial_session, command) -> None:
    response = serial_session.command(command, predicate=lambda line: line.startswith("ERR:"))
    assert response.startswith("ERR:")
