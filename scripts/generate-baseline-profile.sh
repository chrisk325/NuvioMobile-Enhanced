#!/usr/bin/env bash
# Regenerates the Android baseline profile (full distribution) on a connected device or emulator
# and merges the new rules into androidApp/src/main/baseline-prof.txt, keeping every rule already
# there, so a run that reaches fewer screens never loses coverage.
#
# This runs the generator test directly rather than the plugin's `generateBaselineProfile` task:
# with mergeIntoMain that task covers every flavor in one Gradle invocation, which composeApp's
# one-distribution-per-build guard refuses, and it would double the run time.
#
# Usage: scripts/generate-baseline-profile.sh [addon-manifest-url]
set -euo pipefail

cd "$(dirname "$0")/.."

addon_manifest_url="${1:-}"
profile="androidApp/src/main/baseline-prof.txt"
results_dir="baselineprofile/build/outputs/connected_android_test_additional_output"

if ! adb get-state >/dev/null 2>&1; then
  echo "No device or emulator is connected (adb get-state failed)." >&2
  exit 1
fi

available_tasks="$(./gradlew -q -Pnuvio.android.distribution=full :baselineprofile:tasks --all | awk '{print $1}')"
task="$(grep -E '^connectedFullNonMinifiedReleaseAndroidTest$' <<<"${available_tasks}" || true)"
if [[ -z "${task}" ]]; then
  echo "No connectedFullNonMinifiedReleaseAndroidTest task on :baselineprofile. Connected tasks:" >&2
  grep '^connected' <<<"${available_tasks}" >&2 || true
  exit 1
fi

rm -rf "${results_dir}"
args=(
  ":baselineprofile:${task}"
  --stacktrace
  -Pnuvio.android.distribution=full
  "-Pandroid.testInstrumentationRunnerArguments.class=com.nuvio.baselineprofile.BaselineProfileGenerator"
  "-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.enabledRules=BaselineProfile"
)
if [[ -n "${addon_manifest_url}" ]]; then
  args+=("-Pandroid.testInstrumentationRunnerArguments.addonManifestUrl=${addon_manifest_url}")
fi
echo "Running :baselineprofile:${task}"
status=0
./gradlew "${args[@]}" || status=$?

mapfile -t recorded < <(find "${results_dir}" -name '*-baseline-prof.txt' -size +0 2>/dev/null | sort)
if (( ${#recorded[@]} == 0 )); then
  echo "No baseline profile was recorded (test exit status ${status})." >&2
  exit 1
fi
if (( status != 0 )); then
  echo "::warning::Some generator journeys failed (exit ${status}); merging the ones that recorded a profile."
fi

generated_rules="$(cat "${recorded[@]}" | grep -v '^[[:space:]]*$' | LC_ALL=C sort -u | wc -l)"
before=0
sources=("${recorded[@]}")
if [[ -f "${profile}" ]]; then
  before="$(wc -l < "${profile}")"
  sources+=("${profile}")
fi
merged="$(mktemp)"
cat "${sources[@]}" | grep -v '^[[:space:]]*$' | LC_ALL=C sort -u > "${merged}"
mv "${merged}" "${profile}"
after="$(wc -l < "${profile}")"

echo "Baseline profile: ${before} -> ${after} rules (this run recorded ${generated_rules})."
{
  echo "### Baseline profile"
  echo
  echo "- Task: \`:baselineprofile:${task}\`"
  echo "- Journeys recorded: ${#recorded[@]} ($(printf '%s ' "${recorded[@]##*/}"))"
  echo "- Rules recorded this run: ${generated_rules}"
  echo "- Rules before: ${before}"
  echo "- Rules after merge: ${after}"
} >> "${GITHUB_STEP_SUMMARY:-/dev/null}"
