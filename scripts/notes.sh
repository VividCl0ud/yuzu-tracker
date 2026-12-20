#!/usr/bin/env bash
# Prints the CHANGELOG.md section for one version (like 1.0.4), plus the install line.
# Usage: scripts/notes.sh 1.0.4
set -euo pipefail
v="$1"
section=$(awk -v v="$v" '
  /^## / { if (found) exit; if (index($0, "## " v " ") == 1 || $0 == "## " v) { found = 1; next } }
  found { print }
' CHANGELOG.md)
if [ -z "$(printf '%s' "$section" | tr -d '[:space:]')" ]; then
  section="No changelog entry for $v yet. See CHANGELOG.md."
fi
printf '%s\n\n---\nOn the phone: download **YuzuTracker.apk** below and open it to install or update. Settings and keys are kept.\n' "$section"
