#!/usr/bin/env bash
# Prints the CHANGELOG.md section for a version: the lines after '## [<version>] - <date>' up to the
# next '## [' heading. Fails when the section is missing, empty, or still marked Unreleased.
# Usage: changelog-section.sh <version> [CHANGELOG.md]
set -euo pipefail

version="${1:?usage: changelog-section.sh <version> [changelog]}"
file="${2:-CHANGELOG.md}"

heading=$(awk -v ver="$version" 'index($0, "## [" ver "]") == 1 { print; exit }' "$file")
if [ -z "$heading" ]; then
  echo "::error::$file has no '## [$version]' section" >&2
  exit 1
fi
if printf '%s\n' "$heading" | grep -qi 'unreleased'; then
  echo "::error::$file still marks $version as Unreleased: $heading" >&2
  exit 1
fi

section=$(awk -v ver="$version" '
  /^## \[/ {
    if (found) exit
    if (index($0, "## [" ver "]") == 1) found = 1
    next
  }
  found { print }
' "$file")

if [ -z "$(printf '%s' "$section" | tr -d '[:space:]')" ]; then
  echo "::error::The $file section for $version is empty" >&2
  exit 1
fi
printf '%s\n' "$section"
