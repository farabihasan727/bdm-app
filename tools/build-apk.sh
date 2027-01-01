#!/usr/bin/env bash
# Runs on GitHub: builds the APKs, signs them and puts them on the repository's Releases page.
set -uo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME_17_X64:-${JAVA_HOME:-}}"
summary="${GITHUB_STEP_SUMMARY:-/dev/stdout}"
official="${GITHUB_REPOSITORY_OWNER:-}"
: > build.log

# Phones accept an update only when it has the same signature as the installed app. This is its public fingerprint.
fingerprint=ec7b13d588ca1d4b36ccbd5fcbb0dbe9af999d26f81e049914acd2eb3fdbce4b
version="3.3.${GITHUB_RUN_NUMBER:-0}"
phone=app/build/outputs/apk/release

report() {
  {
    echo "## $1"
    echo '```'
    grep -nE '^e: |^GET: |error:|ERROR:|Missing class|What went wrong|Could not|Execution failed|Caused by|^CHECK' -A3 build.log | head -80
    cat app/build/outputs/mapping/release/missing_rules.txt 2>/dev/null | head -40
    echo '```'
  } >> "$summary"
}

stop() {
  echo "CHECK: $1" | tee -a build.log
  report "$1"
  exit 1
}

# A change to the texts alone needs no new APK: people would get an update in which nothing is new. Someone who starts
# this by hand with "Run workflow" always gets one.
if [ "${GITHUB_EVENT_NAME:-}" = push ]; then
  last=$(gh release view --repo "$GITHUB_REPOSITORY" --json tagName --jq .tagName 2>/dev/null)
  if [ -n "$last" ] && git fetch -q --depth 1 origin "refs/tags/$last:refs/tags/$last" 2>/dev/null \
    && git diff --quiet "$last" HEAD -- . ':(exclude)*.md' ':(exclude)tools/build-apk.sh' ':(exclude).github' ':(exclude).gitignore' \
      ':(exclude)public' ':(exclude)api' ':(exclude)vercel.json' ':(exclude).vercelignore'; then
    echo "## Nothing in the app changed. $last stays the newest version of the app" | tee -a "$summary"
    exit 0
  fi
fi

# The secret BDM_SIGNING is one line: alias, password and the key file as base64 text, with a dot between them.
if [ -n "${BDM_SIGNING:-}" ]; then
  line=$(printf '%s' "$BDM_SIGNING" | tr -d '[:space:]')
  case "$line" in *.*.*) ;; *) stop "The secret BDM_SIGNING is not complete. Copy the whole line again" ;; esac
  rest=${line#*.}
  folder=$(mktemp -d)
  trap 'rm -rf "$folder"' EXIT
  export BDM_KEY_FILE="$folder/key.jks" BDM_KEY_ALIAS="${line%%.*}" BDM_KEY_PASSWORD="${rest%%.*}"
  [ -z "${GITHUB_ACTIONS:-}" ] || echo "::add-mask::$BDM_KEY_PASSWORD"
  printf '%s' "${rest#*.}" | base64 -d > "$BDM_KEY_FILE" 2>/dev/null || stop "The secret BDM_SIGNING is damaged. Copy the whole line again"
  "${JAVA_HOME:+$JAVA_HOME/bin/}keytool" -list -keystore "$BDM_KEY_FILE" -storepass "$BDM_KEY_PASSWORD" > /dev/null 2>&1 \
    || stop "The secret BDM_SIGNING is damaged. Copy the whole line again"
elif [ "$official" = farabihasan727 ]; then
  # An APK with another signature could not be installed over the one that people already have.
  stop "The secret BDM_SIGNING is missing. Add it under Settings, Secrets and variables, Actions. Then run this again"
fi
unset BDM_SIGNING

sdk="${ANDROID_HOME:-}/cmdline-tools/latest/bin/sdkmanager"
if [ -x "$sdk" ]; then yes 2>/dev/null | "$sdk" "platforms;android-36" "build-tools;35.0.0" > /dev/null || true; fi

build() {
  rm -rf "$phone"
  ./gradlew :app:assembleRelease --no-daemon --console=plain "$@" 2>&1 | tee build.log
}

# Looks inside the finished APK for the things that shrinking can break without any error message.
check_apk() {
  local apk folder ok=0 name
  apk=$(ls "$phone"/*arm64-v8a*.apk | head -1)
  folder=$(mktemp -d)
  unzip -q "$apk" 'classes*.dex' 'assets/*' -d "$folder" || { echo "CHECK: the APK has no code or no scripts" >> build.log; return 1; }
  for name in com/yausername/youtubedl_android/YoutubeDL com/yausername/ffmpeg/FFmpeg com/yausername/aria2c/Aria2c \
    com/fasterxml/jackson/databind/ObjectMapper org/apache/commons/compress/archivers/zip/AsiExtraField \
    app/bulls/downloadmanager/data/AppDatabase_Impl app/bulls/downloadmanager/passwords/PasswordDatabase_Impl \
    com/k2fsa/sherpa/onnx/OfflineSenseVoiceModelConfig com/k2fsa/sherpa/onnx/OfflineWhisperModelConfig app/bulls/downloadmanager/player/VideoView; do
    if ! grep -qa "L$name;" "$folder"/classes*.dex; then echo "CHECK: $name is missing from the APK" >> build.log; ok=1; fi
  done
  for name in libsherpa-onnx-jni.so libffmpeg.so; do
    if ! unzip -l "$apk" | grep -q "lib/arm64-v8a/$name"; then echo "CHECK: $name is missing from the APK" >> build.log; ok=1; fi
  done
  for name in page.dat yt_adblock.dat login.dat reader.dat; do
    if [ ! -s "$folder/assets/$name" ]; then echo "CHECK: the script $name is missing from the APK" >> build.log; ok=1; fi
  done
  # Mozilla's script for the reading mode. It has to arrive in the APK exactly as it is in the repository.
  if ! cmp -s "$folder/assets/readability.js" app/src/main/assets/readability.js; then echo "CHECK: readability.js is missing from the APK or was changed" >> build.log; ok=1; fi
  rm -rf "$folder"
  return $ok
}

chmod +x gradlew
bash tools/get-sherpa.sh > build.log 2>&1 || { cat build.log; report "The speech library could not be downloaded. Run this again in a few minutes"; exit 1; }
smaller=yes
if ! build || ! check_apk; then
  report "The smaller build failed. Send everything below to the developer"
  # A second try without shrinking, so there is still an APK that works.
  smaller=no
  rm -f app/src/main/baseline-prof.txt
  if ! build -PshrinkCode=false || ! check_apk; then
    report "The build failed. Send everything below to the developer"
    exit 1
  fi
fi

mkdir -p apk
rm -f apk/*
cp "$phone"/*arm64-v8a*.apk apk/BDM.apk
cp "$phone"/*armeabi-v7a*.apk apk/BDM-old-32bit-phones.apk
ls -lh apk

if [ "$official" = farabihasan727 ]; then
  signer=$("${ANDROID_HOME:-}/build-tools/35.0.0/apksigner" verify --print-certs apk/BDM.apk | grep -m1 -i 'SHA-256 digest' | grep -oiE '[0-9a-f]{64}' | tr 'A-F' 'a-f')
  [ "$signer" = "$fingerprint" ] || stop "The APK does not have the signature of the earlier versions, so it was not published"
fi

if [ -n "${GITHUB_RUN_NUMBER:-}" ]; then
  # The website shows this text under "What's new".
  {
    cat WHATS_NEW.md
    echo
    echo "---"
    echo "**BDM.apk** is for almost every phone. Use **BDM-old-32bit-phones.apk** only if it does not install. Android 8.0 or newer."
    [ "$smaller" = yes ] || echo "This build is larger than usual. The reason is on the Actions page."
    echo
    echo "SHA-256"
    echo '```'
    (cd apk && sha256sum -- *.apk)
    echo '```'
    echo "The source code of exactly this version is attached below as \"Source code\"."
  } > notes.md
  # The installed app reads this file once a day and offers the new version.
  points() { awk -v part="## $1" '/^## /{on=($0==part)} on && /^- /{print substr($0,3)}' "${2:-/dev/stdin}" | jq -R . | jq -s .; }
  # Everything that earlier versions brought, for people who skipped some of them. CHANGELOG.md has one "# 3.0" for each.
  one() { jq -n -c --arg version "$1" --argjson bn "$(points বাংলা "$2")" --argjson en "$(points English "$2")" '$ARGS.named'; }
  section=$(mktemp)
  history=$({
    one "${version%.*}" WHATS_NEW.md
    grep -oP '^# \K\d+\.\d+$' CHANGELOG.md | head -7 | while read -r earlier; do
      awk -v part="# $earlier" '/^# /{on=($0==part)} on' CHANGELOG.md > "$section"
      one "$earlier" "$section"
    done
  } | jq -s -c .)
  entry() { jq -n --arg name "$1" --argjson bytes "$(stat -c %s "apk/$1")" --arg sha256 "$(sha256sum "apk/$1" | cut -c1-64)" --argjson parts "$(python3 tools/apk-parts.py "apk/$1" || echo "[]")" '$ARGS.named'; }
  jq -n -c --arg version "$version" --argjson code "$((1000 + GITHUB_RUN_NUMBER))" \
    --argjson new "$(entry BDM.apk)" --argjson old "$(entry BDM-old-32bit-phones.apk)" \
    --argjson bn "$(points বাংলা WHATS_NEW.md)" --argjson en "$(points English WHATS_NEW.md)" --argjson history "$history" \
    '{version: $version, code: $code, files: {"arm64-v8a": $new, "armeabi-v7a": $old}, bn: $bn, en: $en, history: $history}' > apk/update.json \
    || stop "The file for the update inside the app could not be written"
  # Versions up to 3.0 read only the first 64 KB.
  [ "$(stat -c %s apk/update.json)" -lt 60000 ] || stop "update.json is too long. Shorten CHANGELOG.md"
  gh release create "v$version" apk/*.apk apk/update.json --repo "$GITHUB_REPOSITORY" --target "$(git rev-parse HEAD)" \
    --title "BULL DOWNLOAD MANAGER $version" --notes-file notes.md --latest || stop "The release could not be created"
  echo "## Version $version is ready on the Releases page" >> "$summary"
fi
