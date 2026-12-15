#!/usr/bin/env bash
# Builds a signed release and publishes it as the latest GitHub release with an update.json manifest.
# Installed apps see it on their next launch and must update. Requires: keystore.properties, gh (logged in).
# Usage: tools/release.sh owner/repo "ملاحظات الإصدار"
set -euo pipefail
REPO="${1:?owner/repo}"; NOTES="${2:-}"
cd "$(dirname "$0")/.."
./gradlew -q -Ptibyan.updateRepo="$REPO" test :app:assembleRelease
NAME=$(grep -oP 'versionName = "\K[^"]+' app/build.gradle.kts)
CODE=$(grep -oP 'versionCode = \K[0-9]+' app/build.gradle.kts)
OUT=build/release; rm -rf "$OUT"; mkdir -p "$OUT"
APK="$OUT/TIBYAN-$NAME.apk"; cp app/build/outputs/apk/release/app-release.apk "$APK"
SHA=$(sha256sum "$APK" | cut -d' ' -f1)
python3 - "$OUT/update.json" "$CODE" "$NAME" "https://github.com/$REPO/releases/download/v$NAME/TIBYAN-$NAME.apk" "$SHA" "$NOTES" <<'PY'
import json, sys
p, code, name, url, sha, notes = sys.argv[1:]
json.dump({"versionCode": int(code), "versionName": name, "apkUrl": url, "sha256": sha, "notes": notes}, open(p, "w"), ensure_ascii=False)
PY
gh release create "v$NAME" "$APK" "$OUT/update.json" --repo "$REPO" --title "تِبيان $NAME" --notes "${NOTES:-$NAME}" --latest
echo "Published v$NAME ($CODE) sha256=$SHA"
