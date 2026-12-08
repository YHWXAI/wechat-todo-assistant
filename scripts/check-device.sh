#!/bin/bash
# Uses an in-memory database and temporary attachment files. Build assembleRelease first.
set -eu
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
remote=$(adb shell mktemp -d /data/local/tmp/hedge.XXXXXXXX | tr -d '\r')
[[ "$remote" == /data/local/tmp/hedge.* ]] || exit 1
trap 'rm -rf "$tmp"; adb shell rm -rf "$remote"' EXIT
sdk=${ANDROID_HOME:?}
jar=$sdk/platforms/android-35/android.jar
classes=app/build/intermediates/javac/release/compileReleaseJavaWithJavac/classes
javac -cp "$jar:$classes" -d "$tmp" checks/OverdueCleanupCheck.java checks/NoteMigrationCheck.java
"$sdk/build-tools/35.0.0/d8" --min-api 33 --lib "$jar" --classpath "$classes" --output "$tmp/test.jar" "$tmp"/com/wechattodo/assistant/*.class
adb push "$tmp/test.jar" "$remote/test.jar"
adb push app/build/outputs/apk/release/app-release-unsigned.apk "$remote/app.apk"
adb shell chmod 444 "$remote/test.jar" "$remote/app.apk"
adb shell "CLASSPATH=$remote/test.jar:$remote/app.apk app_process / com.wechattodo.assistant.OverdueCleanupCheck"
adb shell "CLASSPATH=$remote/test.jar:$remote/app.apk app_process / com.wechattodo.assistant.NoteMigrationCheck $remote"
