#!/bin/bash
# Archives TibaReady and uploads it to TestFlight.
#
#   ./release.sh              archive and upload
#   ./release.sh --no-upload  archive only, to check that the build and signing work
#
# Needs, once: the Apple developer account signed in under Xcode > Settings > Accounts, and an
# app record in App Store Connect with this project's bundle identifier.
#
# To sign in with an App Store Connect API key instead, set all three of:
#   ASC_KEY_PATH (the .p8 file), ASC_KEY_ID, ASC_ISSUER_ID
set -euo pipefail
cd "$(dirname "$0")"

ARCHIVE=build/TibaReady.xcarchive
# TestFlight needs a build number higher than the last upload; the date and time always is.
BUILD_NUMBER=$(date +%Y%m%d%H%M)

AUTH=()
if [[ -n "${ASC_KEY_PATH:-}" ]]; then
  : "${ASC_KEY_ID:?Set ASC_KEY_ID along with ASC_KEY_PATH}"
  : "${ASC_ISSUER_ID:?Set ASC_ISSUER_ID along with ASC_KEY_PATH}"
  AUTH=(-authenticationKeyPath "$ASC_KEY_PATH" -authenticationKeyID "$ASC_KEY_ID"
        -authenticationKeyIssuerID "$ASC_ISSUER_ID")
fi

echo "Archiving build $BUILD_NUMBER ..."
rm -rf "$ARCHIVE" build/export
# -jobs 3 and nice keep the Mac usable while this runs.
nice -n 10 xcodebuild -project TibaReady.xcodeproj -scheme TibaReady \
  -destination 'generic/platform=iOS' \
  -archivePath "$ARCHIVE" \
  -allowProvisioningUpdates ${AUTH[@]+"${AUTH[@]}"} \
  -jobs 3 -quiet \
  CURRENT_PROJECT_VERSION="$BUILD_NUMBER" \
  archive

if [[ "${1:-}" == "--no-upload" ]]; then
  echo "Archived to $ARCHIVE. Nothing was uploaded."
  exit 0
fi

echo "Uploading to TestFlight ..."
xcodebuild -exportArchive \
  -archivePath "$ARCHIVE" \
  -exportOptionsPlist ExportOptions.plist \
  -exportPath build/export \
  -allowProvisioningUpdates ${AUTH[@]+"${AUTH[@]}"}

echo "Uploaded build $BUILD_NUMBER. It appears in TestFlight once Apple has processed it."
