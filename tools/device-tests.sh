#!/bin/sh
# Runs the device tests with everything they need on the one device that is connected:
#
#     tools/with-test-servers.sh tools/device-tests.sh [further arguments for Gradle]
#
# Tests that are skipped although they are not listed below count as failures.
set -eu
cd "$(dirname "$0")/.."
# Below 1024 a device does not let adb listen, so that rpcbind is found at 1111. FTP needs a port
# for every transfer.
for port in 1446 1447 1448 2222 2622 2623 2624 2120 2121 2122 2625 1111 2049 20048 \
        $(seq 23000 23029) $(seq 23100 23129); do
    adb reverse "tcp:$port" "tcp:$port" >/dev/null
done
# `PlaybackTest` counts what passes, for which it listens itself at the ports that the server names.
for port in $(seq 24000 24029); do
    adb reverse "tcp:$((port + 10000))" "tcp:$port" >/dev/null
done
adb shell svc power stayon true
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
# The app opens videos in the module `player`.
set -- :player:installDebug :app:connectedDebugAndroidTest "$@"
for argument in smbPort=1446 zipPort=1446 largeZipPort=1446 basicFtpPort=2120 networkFixture=true \
        rememberedPasswords=true sshKeyFixture=true; do
    set -- "$@" "-Pandroid.testInstrumentationRunnerArguments.$argument"
done
./gradlew "$@"
python3 - <<'PYTHON'
import pathlib
import re
import xml.etree.ElementTree as xml

# This one needs a screen lock, which would get into the way of all others.
ALLOWED = {"CredentialStoreTest#cancelledUnlockPreservesStoredPolicyAndReleasesPendingKey"}
results = pathlib.Path("app/build/outputs/androidTest-results/connected")
for log in sorted(results.rglob("logcat-*.txt")):
    for line in log.read_text(errors="replace").splitlines():
        if found := re.search(r" I (?:PlaybackTest|TransferTest) *: (.*)", line):
            print(f"{log.stem.rsplit('.', 1)[1]}: {found[1]}")
tests = [case for file in results.rglob("TEST-*.xml") for case in xml.parse(file).iter("testcase")]
skipped = {case.get("classname").rsplit(".", 1)[1] + "#" + case.get("name")
           for case in tests if case.find("skipped") is not None}
print(f"{len(tests)} tests, skipped: {', '.join(sorted(skipped)) or 'none'}")
if not tests or skipped - ALLOWED:
    raise SystemExit("These must not be skipped: " + (", ".join(sorted(skipped - ALLOWED)) or "all of them"))
PYTHON
