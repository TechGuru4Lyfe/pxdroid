#!/bin/bash
# Makes ../px/px.jar (Patience.java as dex). Needs javac and ANDROID_HOME with a platform and build-tools.
set -euo pipefail; cd "$(dirname "$0")"; w=$(mktemp -d); sdk=${ANDROID_HOME:?}
jar=$(ls -d "$sdk"/platforms/android-*/android.jar | sort -V | tail -1); bt=$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)
javac -nowarn --release 8 -d "$w/s" -cp "$jar" $(find stubs -name '*.java')
javac -nowarn --release 8 -d "$w/c" -cp "$w/s:$jar" src/pxdroid/*.java
"$bt/d8" --release --min-api 26 --lib "$jar" --classpath "$w/s" --output "$w/px.jar" "$w"/c/pxdroid/*.class
cp "$w/px.jar" ../px/px.jar; rm -r "$w"; ls -l ../px/px.jar
