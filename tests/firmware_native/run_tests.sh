#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
TEST_DIR="$(mktemp -d)"
trap 'rm -rf -- "$TEST_DIR"' EXIT
"${CXX:-g++}" -std=c++14 -Wall -Wextra -Werror \
    -I "$ROOT/gabot/firmware/gabot" \
    "$ROOT/tests/firmware_native/wrist_motion_test.cpp" -o "$TEST_DIR/wrist-motion-test"
"$TEST_DIR/wrist-motion-test"
