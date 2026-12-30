#!/usr/bin/env bash
# Builds the helper plugin of the crash tests: build.sh <helper.jar> (the classes stay beside it).
# Compiles against the Paper API the Gradle build already fetched (any 26.x); needs a JDK on the PATH.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
out="$(realpath -m "$1")"
cache="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
jars="$(find "$cache" \( -name 'paper-api-26*.jar' -o -name 'adventure-api-*.jar' -o -name 'adventure-key-*.jar' \
    -o -name 'bungeecord-chat-*.jar' -o -name 'guava-3*.jar' -o -name 'jspecify-*.jar' -o -name 'annotations-2*.jar' \) \
    ! -name '*-sources.jar' ! -name '*-javadoc.jar' | sort -r | tr '\n' ':')"
mkdir -p "$out.classes"
javac --release 21 -proc:none -nowarn -Xlint:none -cp "$jars" -d "$out.classes" "$here/CrashHelper.java"
cp "$here/plugin.yml" "$out.classes/"
jar cf "$out" -C "$out.classes" .
echo "$out"
