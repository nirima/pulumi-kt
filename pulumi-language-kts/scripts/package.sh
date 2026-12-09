#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
if [[ $# != 3 || ! $1 =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
    echo "Usage: bash scripts/package.sh vVERSION {darwin|linux} {amd64|arm64}" >&2
    exit 2
fi
version=$1
platform=$2-$3
java_version=v1.40.6
case "$platform" in
    darwin-amd64) sha=5914263ae91ca8485e124ed62a95a5ddd1b56ea9dcdaf977849e889c361c148f ;;
    darwin-arm64) sha=5e94a8d7932c42225e2ceb5484728c2c0d05aab1b675b3b8f1af564215c40a17 ;;
    linux-amd64) sha=a52cf1ae96035da4b92644812846381926e335c4328e6da83a4fc023e4419056 ;;
    linux-arm64) sha=97580d8630a2f96d905ef8455d17907494411022ae813ec1d3610fb954f52e20 ;;
    *) echo "Unsupported platform: $platform" >&2; exit 2 ;;
esac

jar=${KTS_RUNTIME_JAR:-modules/app/build/libs/app-all.jar}
if [[ ! -f $jar ]]; then
    echo "Missing Kotlin runtime JAR: $jar. Build or obtain app-all.jar first, or set KTS_RUNTIME_JAR." >&2
    exit 1
fi

work=$(mktemp -d)
trap 'rm -f "$work/java.tar.gz" "$work/pulumi-language-kts" "$work/pulumi-language-java" "$work/LICENSE" "$work/app-all.jar"; rmdir "$work"' EXIT
curl --http1.1 -fsSL --connect-timeout 15 --max-time 120 --retry 2 --retry-max-time 120 \
    "https://github.com/pulumi/pulumi-java/releases/download/$java_version/pulumi-language-java-$java_version-$platform.tar.gz" \
    -o "$work/java.tar.gz"
if command -v sha256sum >/dev/null; then
    printf '%s  %s\n' "$sha" "$work/java.tar.gz" | sha256sum -c - >&2
else
    printf '%s  %s\n' "$sha" "$work/java.tar.gz" | shasum -a 256 -c - >&2
fi
tar -xzf "$work/java.tar.gz" -C "$work" pulumi-language-java LICENSE
cp "$jar" "$work/app-all.jar"
GOOS=$2 GOARCH=$3 CGO_ENABLED=0 go build -trimpath -o "$work/pulumi-language-kts" .
mkdir -p dist
archive="dist/pulumi-language-kts-$version-$platform.tar.gz"
tar -czf "$archive" -C "$work" pulumi-language-kts pulumi-language-java app-all.jar LICENSE
printf '%s\n' "$archive"
