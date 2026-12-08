#!/bin/bash
# Use only trusted prior APKs. Runs under adb shell with isolated files, never the app UID.
set -eu
old=$(cd "$(dirname "${1:?Pass the trusted v0.2.32 APK}")" && pwd)/$(basename "$1")
cd "$(dirname "$0")/.."
t=$(mktemp -d)
r=$(adb shell mktemp -d /data/local/tmp/accept.XXXXXXXX | tr -d '\r')
[[ "$r" == /data/local/tmp/accept.* ]] || exit 1
run(){ adb shell "CLASSPATH=$r/test.jar:$r/$1.apk app_process / com.wechattodo.assistant.UpgradeFlow $r $2"; }
trap 'if adb shell test -f "$r/own"; then run new clean; fi; adb shell rm -rf "$r"; rm -rf "$t"' EXIT
j=$ANDROID_HOME/platforms/android-35/android.jar
c=app/build/intermediates/javac/release/compileReleaseJavaWithJavac/classes
javac -cp "$j:$c" -d "$t" checks/device/UpgradeFlow.java
"$ANDROID_HOME/build-tools/35.0.0/d8" --min-api 33 --lib "$j" --classpath "$c" --output "$t/test.jar" "$t"/com/wechattodo/assistant/*.class
adb push "$t/test.jar" "$r/test.jar"
adb push "$old" "$r/old.apk"
adb push app/build/outputs/apk/release/app-release-unsigned.apk "$r/new.apk"
adb shell chmod 444 "$r/*"
run old old
run new upgrade
run new reopen
