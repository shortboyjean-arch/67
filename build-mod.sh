#!/bin/sh
# Builds the VOID Fabric mod and bundles it into the launcher.
set -e
cd "$(dirname "$0")/mod"
command -v gradle >/dev/null || { echo "Install Gradle first: brew install gradle"; exit 1; }
[ -f gradlew ] || gradle wrapper --gradle-version 8.12
./gradlew build
cp build/libs/void-mod-0.1.0.jar ../src-tauri/resources/void-mod.jar
echo "Bundled src-tauri/resources/void-mod.jar"
