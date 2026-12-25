#!/usr/bin/env bash
# smoke.sh <apk>: installs the debug APK on the one running emulator or device,
# starts the server's service from adb, and waits for the server's health to
# answer through a forward of its port and for the app to advertise it; then
# reboots the device and waits for it again, started at boot; then stops the
# service and checks that the server shut down cleanly and the app survived.
# ADB names adb.
set -euo pipefail
apk="${1:?usage: smoke.sh <apk>}"
adb="${ADB:-adb}"
pkg=enterprises.legitimate.rabbitears.server
port="${SMOKE_PORT:-18477}"

booted() {
    "$adb" wait-for-device
    for _ in $(seq 1 180); do
        [ "$("$adb" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && return 0
        sleep 2
    done
    echo "error: the device did not finish booting" >&2
    return 1
}

# healthy <what>: waits up to two minutes for the server's health, then prints it.
healthy() {
    "$adb" forward "tcp:$port" tcp:8477 >/dev/null
    for _ in $(seq 1 60); do
        if body="$(curl -fsS --max-time 2 "http://127.0.0.1:$port/api/v2/health" 2>/dev/null)"; then
            echo "$1: $body"
            return 0
        fi
        sleep 2
    done
    echo "error: no health answer $1" >&2
    # The server's first lines hold a crash's cause; the system's last, the app's fate.
    "$adb" logcat -d -s RabbitEarsServer | head -80 >&2
    "$adb" logcat -d -s AndroidRuntime ActivityManager | tail -30 >&2
    return 1
}

# logged <pattern>: waits up to thirty seconds for the app to log a line matching pattern.
logged() {
    for _ in $(seq 1 30); do
        grep -q "$1" <<<"$("$adb" logcat -d -s RabbitEarsServer)" && return 0
        sleep 1
    done
    echo "error: the app never logged \"$1\"" >&2
    "$adb" logcat -d -s RabbitEarsServer | tail -30 >&2
    return 1
}

booted
"$adb" install --no-incremental -r -g "$apk"
# Opening the app, as its person does first, takes it out of the stopped state
# in which Android skips its boot receiver.
"$adb" shell am start -W -n "$pkg/.MainActivity" >/dev/null
"$adb" shell am start-foreground-service -n "$pkg/.ServerService"
healthy "started from adb"
logged "Advertised as"

# The package manager saves that the app left the stopped state ten seconds
# after it did; a reboot sooner forgets it, and the boot receiver is skipped.
sleep 15
"$adb" reboot
booted
healthy "after reboot"
logged "Advertised as"

"$adb" logcat -b crash -c
# am stopservice exits 255 even when it stops the service.
"$adb" shell am stopservice -n "$pkg/.ServerService" >/dev/null 2>&1 || true
logged "Rabbit Ears stopped with status"
logged "Rabbit Ears stopped with status 0"
if grep -q "$pkg" <<<"$("$adb" logcat -b crash -d)"; then
    echo "error: the app crashed when its service stopped" >&2
    "$adb" logcat -b crash -d | head -40 >&2
    exit 1
fi
if curl -fsS --max-time 2 "http://127.0.0.1:$port/api/v2/health" >/dev/null 2>&1; then
    echo "error: the server still answers after its service stopped" >&2
    exit 1
fi
echo "stopped cleanly"
