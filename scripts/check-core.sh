#!/bin/bash
# Run after :app:compileReleaseJavaWithJavac. No signing keys or private chat data required.
set -eu
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
classes=app/build/intermediates/javac/release/compileReleaseJavaWithJavac/classes
cp="$tmp:$classes:${ANDROID_HOME:?}/platforms/android-35/android.jar"
frames=app/src/main/res/raw/notification_frames.tsv
javac -encoding UTF-8 -cp "$cp" -d "$tmp" checks/*Check.java
for file in checks/*Check.java; do
  name=$(basename "$file" .java)
  set --
  case "$name" in
    OverdueCleanupCheck|NoteMigrationCheck) continue ;; # scripts/check-device.sh
    NotificationChoiceCheck|NotificationContextCheck|NotificationEvidenceCheck|SuggestionPolicyCheck) set -- "$frames" ;;
  esac
  echo "Running $name"
  java -ea -cp "$cp" "com.wechattodo.assistant.$name" "$@"
done
