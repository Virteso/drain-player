#!/bin/sh
# Builds the release APK: app/build/outputs/apk/release/app-release.apk
#
# It's signed with this computer's debug key, like the app that's on the phone already: Android only
# installs an update that has the same key.
#
# "./release.sh install" also installs it on the connected device, keeping the app's data. With several
# devices, choose one by setting ANDROID_SERIAL (see "adb devices").
set -eu
cd "$(dirname "$0")"

out=app/build/outputs/apk/release
# So an old APK can't pass for this build's
rm -f "$out"/*.apk
./gradlew :app:assembleRelease

sdk=${ANDROID_HOME:-$(sed -n 's/^sdk\.dir=//p' local.properties)}
apksigner=$(find "$sdk"/build-tools/*/apksigner | sort -V | tail -n 1)
# Every debug key has this password
"$apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --v1-signing-enabled false --v4-signing-enabled false \
	--out "$out/app-release.apk" "$out/app-release-unsigned.apk"
"$apksigner" verify "$out/app-release.apk"
echo "Signed: $out/app-release.apk"

if [ "${1:-}" = install ]; then
	adb install -r "$out/app-release.apk"
	# Compiled ahead, so it starts fast from the first time
	adb shell cmd package compile -m speed -f com.infesto.drain
fi
