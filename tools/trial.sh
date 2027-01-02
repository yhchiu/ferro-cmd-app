#!/bin/bash
# The same test with the viewer as it was and as it is corrected.
V=app/src/main/java/dev/ferro/commander/FileViewer.kt; C=dev.ferro.commander.ArchiveBrowserTest
adb shell svc power stayon true; adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard
try() { ./gradlew :app:connectedDebugAndroidTest "${@:2}" "-Pandroid.testInstrumentationRunnerArguments.class=$C#buttonsOfTheViewerWaitForTheFirstPage,$C#browseSparseLog" > out.txt 2>&1; echo "RESULT $1: exit $?"; grep -E "FAILED|AssertionError|Finished|^e: " out.txt | cut -c1-300 | sed "s/^/RESULT $1: /"; }
try before "$@"
cp tools/fixed.txt $V
try after "$@"
