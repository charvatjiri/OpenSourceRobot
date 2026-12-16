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
