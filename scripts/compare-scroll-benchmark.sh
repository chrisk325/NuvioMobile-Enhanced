#!/usr/bin/env bash
# Runs ScrollBenchmark on two builds of the app in turns on one emulator, so that a slower or faster
# machine does not pass for a difference between them. See the "compare_ref" input of the workflow.
#
# Usage: scripts/compare-scroll-benchmark.sh [addon-manifest-url] [iterations]
# Expects the APK of the other build in ${RUNNER_TEMP}/before-apk.
set -euo pipefail

cd "$(dirname "$0")/.."

addon_manifest_url="${1:-}"
iterations="${2:-3}"
results_dir="baselineprofile/build/device-output/scroll-benchmark"
rm -rf "${results_dir}"

status=0
for round in 1 2; do
  for build in before after; do
    apk_dir=""
    [[ "${build}" == before ]] && apk_dir="${RUNNER_TEMP}/before-apk"
    APP_APK_DIR="${apk_dir}" ./scripts/run-device-instrumentation.sh benchmarkRelease \
      com.nuvio.baselineprofile.ScrollBenchmark "${results_dir}/${build}-${round}" \
      "androidx.benchmark.enabledRules=Macrobenchmark" \
      "androidx.benchmark.suppressErrors=EMULATOR,LOW-BATTERY" \
      "benchmarkIterations=${iterations}" \
      "benchmarkModes=BaselineProfile" \
      "addonManifestUrl=${addon_manifest_url}" || status=$?
  done
done

summary="$(python3 - "${results_dir}" <<'PY'
import collections, glob, json, os, sys

frames = collections.defaultdict(list)
for path in glob.glob(os.path.join(sys.argv[1], "*", "**", "*benchmarkData.json"), recursive=True):
    build = os.path.relpath(path, sys.argv[1]).split("-")[0]
    with open(path) as f:
        for bench in json.load(f).get("benchmarks", []):
            runs = bench.get("sampledMetrics", {}).get("frameDurationCpuMs", {}).get("runs", [])
            frames[bench["name"].split("[")[0], build] += [v for run in runs for v in run]

def at(values, part):
    values = sorted(values)
    return f"{values[min(len(values) - 1, int(len(values) * part))]:.1f}" if values else "n/a"

print("| Journey | Build | Frames | CPU ms P50 | P90 | P99 |")
print("|---|---|---|---|---|---|")
for name in sorted({name for name, _ in frames}):
    for build in ("before", "after"):
        v = frames[name, build]
        print(f"| {name} | {build} | {len(v)} | {at(v, .5)} | {at(v, .9)} | {at(v, .99)} |")
PY
)"

echo "${summary}"
{
  echo "### Scroll benchmark, two builds in turns"
  echo
  echo "${summary}"
} >> "${GITHUB_STEP_SUMMARY:-/dev/null}"

exit "${status}"
