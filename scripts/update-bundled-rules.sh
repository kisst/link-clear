#!/usr/bin/env bash
# Refresh the ruleset bundled in :core from the published Link Clear rules
# (https://github.com/kisst/link-clear-rules), verifying its SHA-256 against
# the published hash (the minified build, as served to the app). Records the source commit next to it so every release
# says exactly which rules it ships. Commit the result like any other change.
set -euo pipefail

BASE_URL="${BASE_URL:-https://kisst.github.io/link-clear-rules}"
DEST_DIR="$(cd "$(dirname "$0")/.." && pwd)/core/src/main/resources/linkclear"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

curl -fsSL "$BASE_URL/data.minify.json" -o "$tmp/data.min.json"
curl -fsSL "$BASE_URL/rules.minify.hash" -o "$tmp/rules.min.hash"
curl -fsSL "$BASE_URL/commit.txt" -o "$tmp/commit.txt"

expected="$(tr -d '[:space:]' < "$tmp/rules.min.hash")"
actual="$(sha256sum "$tmp/data.min.json" | awk '{print $1}')"
if [ "$expected" != "$actual" ]; then
  echo "hash mismatch: published $expected, downloaded $actual" >&2
  exit 1
fi

cp "$tmp/data.min.json" "$DEST_DIR/data.min.json"
echo "https://github.com/kisst/link-clear-rules/commit/$(tr -d '[:space:]' < "$tmp/commit.txt")" > "$DEST_DIR/SOURCE"
echo "Bundled rules updated to $(cat "$DEST_DIR/SOURCE")"
