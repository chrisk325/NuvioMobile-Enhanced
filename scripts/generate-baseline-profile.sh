#!/usr/bin/env bash
# Records the Android baseline profile (full distribution) on a connected device or emulator and
# merges the new rules into androidApp/src/main/baseline-prof.txt, keeping every rule already
# there, so a run that reaches fewer screens never loses coverage.
#
# Build the APKs first, without the emulator running:
#   ./gradlew :androidApp:packageFullNonMinifiedRelease :baselineprofile:packageFullNonMinifiedRelease \
#     -Pnuvio.android.distribution=full
#
# Usage: scripts/generate-baseline-profile.sh [addon-manifest-url]
set -euo pipefail

cd "$(dirname "$0")/.."

addon_manifest_url="${1:-}"
profile="androidApp/src/main/baseline-prof.txt"
output_dir="baselineprofile/build/device-output/baseline-profile"
rm -rf "${output_dir}"

status=0
./scripts/run-device-instrumentation.sh nonMinifiedRelease \
  com.nuvio.baselineprofile.BaselineProfileGenerator "${output_dir}" \
  "androidx.benchmark.enabledRules=BaselineProfile" \
  "androidx.benchmark.suppressErrors=EMULATOR,LOW-BATTERY" \
  "addonManifestUrl=${addon_manifest_url}" || status=$?

# Journeys recorded with includeInStartupProfile write "-startup-prof.txt", the others
# "-baseline-prof.txt"; both hold baseline profile rules. Skip the timestamped duplicates.
mapfile -t recorded < <(find "${output_dir}" \( -name '*-baseline-prof.txt' -o -name '*-startup-prof.txt' \) \
  -size +0 2>/dev/null | grep -vE -- '-prof-[0-9]{4}-[0-9]{2}-[0-9]{2}-' | sort)
if (( ${#recorded[@]} == 0 )); then
  echo "No baseline profile was recorded (instrumentation exit status ${status})." >&2
  exit 1
fi
if (( status != 0 )); then
  echo "::warning::Some generator journeys failed; merging the ones that recorded a profile."
fi

# `awk 1` ends every file with a newline so the
# last rule of one file is never glued onto the first rule of the next.
# Keep only lines in ART's human-readable profile format (class, method or wildcard rules).
valid_rules() {
  awk 1 "$@" | grep -v '^[[:space:]]*$' \
    | grep -E '^[HSP]*\[*L[^;[:space:]]+;(->[^([:space:]]+\([^)[:space:]]*\)[^[:space:]]+)?$|\*' \
    | LC_ALL=C sort -u
}
generated_rules="$(valid_rules "${recorded[@]}" | wc -l)"
before=0
sources=("${recorded[@]}")
if [[ -f "${profile}" ]]; then
  before="$(wc -l < "${profile}")"
  sources+=("${profile}")
fi
merged="$(mktemp)"
valid_rules "${sources[@]}" > "${merged}"
mv "${merged}" "${profile}"
after="$(wc -l < "${profile}")"

echo "Baseline profile: ${before} -> ${after} rules (this run recorded ${generated_rules})."
{
  echo "### Baseline profile"
  echo
  echo "- Journeys recorded: ${#recorded[@]} ($(printf '%s ' "${recorded[@]##*/}"))"
  echo "- Rules recorded this run: ${generated_rules}"
  echo "- Rules before: ${before}"
  echo "- Rules after merge: ${after}"
} >> "${GITHUB_STEP_SUMMARY:-/dev/null}"
