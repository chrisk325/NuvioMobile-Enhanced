#!/usr/bin/env bash

set -euo pipefail

repository_root="$(cd "$(dirname "$0")/.." && pwd -P)"
engine_version=0.1.7
engine_checksum=be47a8726c00b990baecd5a41cfe0ba4cc4065d50cdc56020d44c710ee6f5b87
engine_root="${NUVIO_ENGINE_ROOT:-${repository_root}/../nuvio-engine}"
engine_framework="${engine_root}/platform/apple/NuvioEngine.xcframework"
# The Usenet engine library, released by the fork's "iOS library" workflow for one engine source.
usenet_release=usenet-ios-0c596a208f21df45
usenet_checksum=52ca68dbf728a11051b38309b3b4514a73d334bc2f41c3705590062c815a9572
usenet_root="${NUVIO_USENET_ROOT:-${repository_root}/../nuvio-usenet}"
usenet_framework="${usenet_root}/NuvioUsenet.xcframework"

if [[ ! -f "${repository_root}/MPVKit/Package.swift" ]]; then
    git -C "${repository_root}" submodule update --init --depth 1 MPVKit
fi

temporary_directory="$(mktemp -d "${TMPDIR:-/tmp}/nuvio-ios-dependencies.XXXXXX")"
trap 'rm -rf "${temporary_directory}"' EXIT

prepare_usenet() {
    if [[ -f "${usenet_framework}/Info.plist" ]]; then
        return 0
    fi
    if [[ -z "${usenet_checksum}" ]]; then
        echo "NuvioUsenet.xcframework is missing: build it with the engine's scripts/build_ios.sh at the commit in" >&2
        echo "scripts/usenet-engine-ios.env and copy it to ${usenet_framework}, or set usenet_checksum to the SHA-256" >&2
        echo "of the ${usenet_release} release's NuvioUsenet.xcframework.zip." >&2
        return 1
    fi
    local archive="${temporary_directory}/NuvioUsenet.xcframework.zip"
    curl --fail --location --retry 5 --retry-all-errors --silent --show-error \
        --output "${archive}" \
        "https://github.com/chrisk325/nuvio-usenet-engine/releases/download/${usenet_release}/NuvioUsenet.xcframework.zip"
    local actual
    actual="$(shasum -a 256 "${archive}" | awk '{print $1}')"
    if [[ "${actual}" != "${usenet_checksum}" ]]; then
        echo "NuvioUsenet.xcframework checksum mismatch." >&2
        return 1
    fi
    local extraction="${temporary_directory}/usenet"
    mkdir -p "${extraction}"
    unzip -q "${archive}" -d "${extraction}"
    local source="${extraction}/NuvioUsenet.xcframework"
    local slice
    for slice in ios-arm64 ios-arm64_x86_64-simulator; do
        if [[ ! -f "${source}/${slice}/libnuvio_usenet.a" || ! -f "${source}/${slice}/Headers/nuvio_usenet.h" ]]; then
            echo "NuvioUsenet.xcframework does not contain the ${slice} library." >&2
            return 1
        fi
    done
    mkdir -p "${usenet_root}"
    ditto "${source}" "${usenet_framework}"
}

prepare_usenet

if [[ -f "${engine_framework}/Info.plist" ]]; then
    exit 0
fi

archive="${temporary_directory}/nuvio-engine-apple-${engine_version}.zip"
curl --fail --location --retry 5 --retry-all-errors --silent --show-error \
    --output "${archive}" \
    "https://github.com/NuvioMedia/nuvio-engine/releases/download/v${engine_version}/nuvio-engine-apple-${engine_version}.zip"

actual_checksum="$(shasum -a 256 "${archive}" | awk '{print $1}')"
if [[ "${actual_checksum}" != "${engine_checksum}" ]]; then
    echo "Nuvio Engine Apple package checksum mismatch." >&2
    exit 1
fi

extraction_root="${temporary_directory}/extracted"
mkdir -p "${extraction_root}"
unzip -q "${archive}" -d "${extraction_root}"
source_framework="$(find "${extraction_root}" -type d -name NuvioEngine.xcframework -print -quit)"
if [[ -z "${source_framework}" || ! -f "${source_framework}/Info.plist" ]]; then
    echo "Nuvio Engine Apple package does not contain NuvioEngine.xcframework." >&2
    exit 1
fi
if [[ ! -f "${source_framework}/ios-arm64/libCNuvioEngine.a" ]]; then
    echo "Nuvio Engine Apple package does not contain the iOS arm64 library." >&2
    exit 1
fi

mkdir -p "$(dirname "${engine_framework}")"
ditto "${source_framework}" "${engine_framework}"
