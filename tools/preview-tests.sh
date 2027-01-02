#!/bin/sh
# Tries the minified app, which is a release apart from its signature, on the one device that is connected:
#
#     tools/with-test-servers.sh tools/preview-tests.sh [further arguments for Gradle]
#
# The device has to be in English. Whatever the app has saved there is lost.
set -eu
cd "$(dirname "$0")/.."
for port in 1446 2222 2625; do
    adb reverse "tcp:$port" "tcp:$port" >/dev/null
done
adb shell svc power stayon true
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
./gradlew :player:installDebug :e2e:connectedPreviewAndroidTest "$@"
