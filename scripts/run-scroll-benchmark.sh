#!/usr/bin/env bash
# Runs ScrollBenchmark (frame timing while scrolling home, details, a catalog grid and the tabs)
# on a connected device or emulator and writes a summary table.
#
# Usage: scripts/run-scroll-benchmark.sh [addon-manifest-url] [iterations]
set -euo pipefail

cd "$(dirname "$0")/.."

addon_manifest_url="${1:-}"
iterations="${2:-5}"
results_dir="baselineprofile/build/outputs/connected_android_test_additional_output"

if ! adb get-state >/dev/null 2>&1; then
  echo "No device or emulator is connected (adb get-state failed)." >&2
  exit 1
fi

# The benchmark variant the baselineprofile plugin adds to this module, for the full flavor.
available_tasks="$(./gradlew -q -Pnuvio.android.distribution=full :baselineprofile:tasks --all | awk '{print $1}')"
task="$(grep -E '^connectedFull(Benchmark)?(Release)?(Benchmark)?AndroidTest$' <<<"${available_tasks}" | grep -i benchmark | head -n 1 || true)"
if [[ -z "${task}" ]]; then
  echo "No benchmark test task found on :baselineprofile. Available connected tasks:" >&2
  grep '^connected' <<<"${available_tasks}" >&2 || true
  exit 1
fi
echo "Running :baselineprofile:${task}"

args=(
  ":baselineprofile:${task}"
  --stacktrace
  -Pnuvio.android.distribution=full
  "-Pandroid.testInstrumentationRunnerArguments.class=com.nuvio.baselineprofile.ScrollBenchmark"
  "-Pandroid.testInstrumentationRunnerArguments.benchmarkIterations=${iterations}"
)
if [[ "$(adb shell getprop ro.kernel.qemu 2>/dev/null | tr -d '\r')" == "1" ]]; then
  # Frame times on an emulator are only comparable with each other; allow the run anyway.
  args+=("-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR,LOW-BATTERY")
fi
if [[ -n "${addon_manifest_url}" ]]; then
  args+=("-Pandroid.testInstrumentationRunnerArguments.addonManifestUrl=${addon_manifest_url}")
fi

status=0
./gradlew "${args[@]}" || status=$?

summary="$(python3 - "${results_dir}" <<'PY'
import glob, json, os, sys

files = glob.glob(os.path.join(sys.argv[1], "**", "*benchmarkData.json"), recursive=True)
rows = []
for path in files:
    with open(path) as f:
        data = json.load(f)
    for bench in data.get("benchmarks", []):
        sampled = bench.get("sampledMetrics", {})
        metrics = bench.get("metrics", {})
        cpu = sampled.get("frameDurationCpuMs", {})
        overrun = sampled.get("frameOverrunMs", {})
        runs = [v for run in overrun.get("runs", []) for v in run]
        jank = f"{100 * sum(1 for v in runs if v > 0) / len(runs):.1f}%" if runs else "n/a"
        frames = metrics.get("frameCount", {}).get("median")
        def ms(d, k):
            v = d.get(k)
            return f"{v:.1f}" if isinstance(v, (int, float)) else "n/a"
        rows.append((bench.get("name", "?"), frames, ms(cpu, "P50"), ms(cpu, "P90"), ms(cpu, "P99"),
                     ms(overrun, "P50"), ms(overrun, "P90"), ms(overrun, "P99"), jank))

if not rows:
    print("No benchmark results were written.")
    sys.exit(0)
rows.sort()
print("| Benchmark | Frames (median) | CPU ms P50 | P90 | P99 | Overrun ms P50 | P90 | P99 | Janky frames |")
print("|---|---|---|---|---|---|---|---|---|")
for r in rows:
    print("| " + " | ".join("n/a" if v is None else str(v) for v in r) + " |")
print()
print("Overrun = how far past its deadline a frame finished (negative is on time). "
      "Janky frames = share of frames with overrun > 0. Lower is better everywhere.")
PY
)"

echo "${summary}"
{
  echo "### Scroll benchmark"
  echo
  echo "- Task: \`:baselineprofile:${task}\`, ${iterations} iterations per journey"
  echo
  echo "${summary}"
} >> "${GITHUB_STEP_SUMMARY:-/dev/null}"

exit "${status}"
