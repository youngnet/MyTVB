#!/usr/bin/env bash
# 全程替代 curl，模拟镜像、重定向和缺失的 APK。
set -euo pipefail
cd "$(dirname "$0")/.."
export GITHUB_ACTIONS=false
curl() {
    local out url
    while (($#)); do
        if [[ $1 == -o ]]; then shift; out=$1; fi
        url=$1
        shift
    done
    if [[ $url == */version.json ]]; then
        case "$CASE" in
            wrong) sed 's/\.apk"/-bad.apk"/' version.json > "$out" ;;
            stale) if [[ $url == https://github.com/* ]]; then cat version.json; else echo '{}'; fi > "$out" ;;
            *) cat version.json > "$out" ;;
        esac
    else
        [[ $url == */MyTVB-v*-release.apk ]] || return 1
        [[ $CASE != missing ]] || return 22
        printf 'HTTP/2 302\r\nContent-Length: 3000000\r\nHTTP/2 200\r\n' > "$out"
        case "$CASE" in
            tiny) echo 'Content-Length: 20' >> "$out" ;;
            html) echo 'Content-Type: text/html' >> "$out" ;;
            *) echo 'Content-Length: 3000000' >> "$out" ;;
        esac
    fi
    printf 200
}
for CASE in ok stale wrong missing tiny html; do
    export CASE
    if (source scripts/verify_release_assets.sh) >/dev/null 2>&1; then
        [[ "$CASE" == ok || "$CASE" == stale ]] || { echo "Unexpected pass $CASE"; exit 1; }
    else
        [[ "$CASE" != ok && "$CASE" != stale ]] || { echo "Unexpected failure $CASE"; exit 1; }
    fi
    echo "PASS $CASE"
done
