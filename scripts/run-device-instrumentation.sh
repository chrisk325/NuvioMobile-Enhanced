#!/usr/bin/env bash
# Installs the already-built app and :baselineprofile test APKs (full distribution) on the connected
# device and runs one test class with `am instrument`, then pulls the test's output files.
#
# No Gradle runs here on purpose: on a CI runner, Gradle configuring this project next to a booted
# emulator starves it until adb drops the device. Build the APKs first (see the workflows), then
# boot the emulator and run this.
#
# Usage: scripts/run-device-instrumentation.sh <variant> <test-class> <output-dir> [key=value ...]
#   variant: nonMinifiedRelease (profile generation) or benchmarkRelease (benchmarks)
#   key=value pairs are passed to the test as instrumentation arguments (-e key value).
set -euo pipefail

cd "$(dirname "$0")/.."

variant="$1"
test_class="$2"
output_dir="$3"
shift 3

find_apk() {
  local dir="$1"
  local apks
  mapfile -t apks < <(find "${dir}" -name '*.apk' 2>/dev/null | sort)
  if (( ${#apks[@]} == 0 )); then
    echo "No APK in ${dir}; build it first." >&2
    return 1
  fi
  # With ABI splits there is one APK per ABI: take the emulator's (x86_64), else a universal one.
  local apk
  for apk in "${apks[@]}"; do [[ "${apk}" == *x86_64* ]] && { echo "${apk}"; return; }; done
  for apk in "${apks[@]}"; do [[ "${apk}" == *universal* ]] && { echo "${apk}"; return; }; done
  echo "${apks[0]}"
}

# APP_APK_DIR: another build of the app to run the same tests on.
app_apk="$(find_apk "${APP_APK_DIR:-androidApp/build/outputs/apk/full/${variant}}")"
test_apk="$(find_apk "baselineprofile/build/outputs/apk/full/${variant}")"

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
aapt2="$(ls -1 "${sdk}"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -n 1)"
if [[ -z "${aapt2}" ]]; then
  echo "aapt2 not found under ${sdk}/build-tools." >&2
  exit 1
fi
app_package="$("${aapt2}" dump packagename "${app_apk}")"
test_package="$("${aapt2}" dump packagename "${test_apk}")"
echo "App:  ${app_package} (${app_apk})"
echo "Test: ${test_package} (${test_apk})"
# How much of the app its baseline profile covers, as the wildcard rules only expand in the build.
unzip -l "${app_apk}" 'assets/dexopt/*' || true

adb wait-for-device
adb install -r -t -g "${app_apk}"
adb install -r -t -g "${test_apk}"

runner="$(adb shell pm list instrumentation | tr -d '\r' | sed -n "s/^instrumentation:\(${test_package}\/[^ ]*\).*/\1/p" | head -n 1)"
if [[ -z "${runner}" ]]; then
  echo "No instrumentation runner registered for ${test_package}." >&2
  exit 1
fi

device_output="/sdcard/Android/media/${test_package}"
adb shell rm -rf "${device_output}" || true

instrument_args=(-w -r -e class "${test_class}" -e targetAppId "${app_package}")
for pair in "$@"; do
  [[ -z "${pair#*=}" ]] && continue
  instrument_args+=(-e "${pair%%=*}" "${pair#*=}")
done

mkdir -p "${output_dir}"
# Keep the device log next to the results, so a crash or a stuck screen can be diagnosed afterwards.
adb logcat -c || true
adb logcat -v time > "${output_dir}/logcat.txt" 2>&1 &
logcat_pid=$!
trap 'kill "${logcat_pid}" 2>/dev/null || true' EXIT

log="$(mktemp)"
echo "Running ${test_class} with ${runner}"
adb shell am instrument "${instrument_args[@]}" "${runner}" | tr -d '\r' | tee "${log}"

adb pull "${device_output}/." "${output_dir}/" >/dev/null 2>&1 || echo "No test output files on the device."
echo "Pulled test output to ${output_dir}:"
ls -la "${output_dir}" || true

if grep -q '^OK (' "${log}"; then
  exit 0
fi
echo "Some tests did not pass (see the instrumentation output above). Last device log lines:" >&2
tail -n 80 "${output_dir}/logcat.txt" >&2 || true
exit 1
