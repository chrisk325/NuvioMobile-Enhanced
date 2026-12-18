#!/usr/bin/env bash
# Regenerates the Android baseline profile on a connected device or emulator and merges the new
# rules into androidApp/src/main/baseline-prof.txt, keeping every rule already there (so a run on
# a bare emulator that reaches fewer screens never loses coverage).
#
# Usage: scripts/generate-baseline-profile.sh [addon-manifest-url]
set -euo pipefail

cd "$(dirname "$0")/.."

addon_manifest_url="${1:-}"
profile="androidApp/src/main/baseline-prof.txt"

if ! adb get-state >/dev/null 2>&1; then
  echo "No device or emulator is connected (adb get-state failed)." >&2
  exit 1
fi

# The task name depends on the baselineprofile plugin's settings; use the most specific one there is.
available_tasks="$(./gradlew -q :androidApp:tasks --all | awk '{print $1}')"
task=""
for candidate in generateFullReleaseBaselineProfile generateFullBaselineProfile generateBaselineProfile; do
  if grep -qx "${candidate}" <<<"${available_tasks}"; then
    task="${candidate}"
    break
  fi
done
if [[ -z "${task}" ]]; then
  echo "No baseline profile generation task found on :androidApp." >&2
  exit 1
fi
echo "Running :androidApp:${task}"

gradle_args=(":androidApp:${task}" --stacktrace)
if [[ -n "${addon_manifest_url}" ]]; then
  gradle_args+=("-Pandroid.testInstrumentationRunnerArguments.addonManifestUrl=${addon_manifest_url}")
fi
./gradlew "${gradle_args[@]}"

generated="$(find androidApp/src -path '*/generated/baselineProfiles/baseline-prof.txt' -print -quit)"
if [[ -z "${generated}" || ! -s "${generated}" ]]; then
  echo "The generation task finished but wrote no baseline-prof.txt." >&2
  exit 1
fi

generated_rules="$(wc -l < "${generated}")"
before=0
sources=("${generated}")
if [[ -f "${profile}" ]]; then
  before="$(wc -l < "${profile}")"
  sources+=("${profile}")
fi
merged="$(mktemp)"
cat "${sources[@]}" | grep -v '^[[:space:]]*$' | LC_ALL=C sort -u > "${merged}"
mv "${merged}" "${profile}"
# The merged copy in src/main is the one to keep; leaving this one too would list every rule twice.
rm -f "${generated}"
after="$(wc -l < "${profile}")"

echo "Baseline profile: ${before} -> ${after} rules (this run recorded ${generated_rules})."
{
  echo "### Baseline profile"
  echo
  echo "- Task: \`:androidApp:${task}\`"
  echo "- Rules recorded this run: ${generated_rules}"
  echo "- Rules before: ${before}"
  echo "- Rules after merge: ${after}"
  startup="$(find androidApp/src -path '*/generated/baselineProfiles/startup-prof.txt' -print -quit)"
  if [[ -n "${startup}" ]]; then
    echo "- Startup profile: \`${startup}\` ($(wc -l < "${startup}") rules)"
  fi
} >> "${GITHUB_STEP_SUMMARY:-/dev/null}"
