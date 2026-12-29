#!/usr/bin/env bash
# Puts the Android jars Robolectric needs where it looks for them (~/.m2), with retries.
#
# Left alone, Robolectric downloads them in the middle of the tests and never retries, so one bad
# connection fails hundreds of tests that have nothing wrong with them.
#
# The versions go with the Robolectric version in gradle/libs.versions.toml: one jar for targetSdk
# (34) and one for the tests marked @Config(sdk = [30]). If they fall behind, nothing breaks:
# Robolectric downloads what's missing itself, as before.
set -euo pipefail

versions=(14-robolectric-10818077-i6 11-robolectric-6757853-i6)
artifact=android-all-instrumented
base=https://repo1.maven.org/maven2/org/robolectric/$artifact
repo=${ROBOLECTRIC_REPO:-$HOME/.m2/repository/org/robolectric/$artifact}

fetch() {
  curl -fsSL --retry 5 --retry-all-errors --retry-delay 5 -o "$2" "$1"
}

sha512() {
  if command -v sha512sum > /dev/null; then sha512sum "$1"; else shasum -a 512 "$1"; fi | cut -d' ' -f1
}

for version in "${versions[@]}"; do
  name=$artifact-$version
  dir=$repo/$version
  if [ -f "$dir/$name.jar" ]; then
    echo "$name: already here"
    continue
  fi
  # Checked in a folder of its own, then moved, so a half-finished download is never left behind.
  mkdir -p "$repo"
  tmp=$(mktemp -d "$repo/.fetch-XXXXXX")
  trap 'rm -rf "$tmp"' EXIT
  for file in "$name.pom" "$name.jar"; do
    fetch "$base/$version/$file" "$tmp/$file"
    fetch "$base/$version/$file.sha512" "$tmp/$file.sha512"
    if [ "$(sha512 "$tmp/$file")" != "$(cut -c1-128 "$tmp/$file.sha512")" ]; then
      echo "$file does not match its checksum" >&2
      exit 1
    fi
  done
  mkdir -p "$dir"
  mv "$tmp"/* "$dir"/
  rm -rf "$tmp"
  echo "$name: downloaded"
done
