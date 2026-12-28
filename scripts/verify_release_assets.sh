#!/usr/bin/env bash
# 用法：bash scripts/verify_release_assets.sh [HTTP 代理地址]
set -euo pipefail
cd "$(dirname "$0")/.."
# Windows 的 python3 可能仅是商店占位程序，实际运行后再选解释器。
python_bin=""
for candidate in python3 python; do
    if "$candidate" -c 'import sys; sys.exit(sys.version_info < (3, 8))' >/dev/null 2>&1; then
        python_bin=$candidate
        break
    fi
done
if [[ -z $python_bin ]]; then echo "需要 Python 3.8 或更高版本" >&2; exit 1; fi
export PYTHONUTF8=1
expected=$("$python_bin" scripts/release_checks.py) || exit 1
read -r version apk <<< "${expected%$'\r'}"
base="https://github.com/${GITHUB_REPOSITORY:-youngnet/MyTVB}/releases/latest/download"
candidates=("https://ghfast.top/$base" "https://gh.ddlc.top/$base" "https://ghproxy.net/$base" "$base")
# 发布任务必须查源站，禁止缓存命中掩盖本次上传失败。
if [[ ${GITHUB_ACTIONS:-} == true ]]; then candidates=("$base"); fi
args=(-fsSL --connect-timeout 8 --max-time 20 --proto '=https')
if [[ -n ${1:-} ]]; then args+=(-x "$1"); fi
tmp=$(mktemp -d "${TMPDIR:-${TEMP:-/tmp}}/mytvb.XXXXXXXX") || exit 1
trap 'rm -f "$tmp/version.json" "$tmp/headers" "$tmp/$apk" "$tmp/$apk.sha256"; rmdir "$tmp"' EXIT

for url in "${candidates[@]}"; do
    echo "检查 $url"
    if ! status=$(curl "${args[@]}" --max-filesize 1048576 -o "$tmp/version.json" -w '%{http_code}' "$url/version.json") ||
       [[ $status != 200 ]] || ! "$python_bin" scripts/release_checks.py "$tmp/version.json" >/dev/null; then
        continue
    fi
    if ! status=$(curl "${args[@]}" -I -o "$tmp/headers" -w '%{http_code}' "$url/$apk") ||
       [[ $status != 200 ]]; then
        continue
    fi
    # 重定向的 Content-Length 不属于最终文件。拒绝伪装成 200 的错误页。
    if size=$(awk '
        /^HTTP\// { size=0; html=0 }
        tolower($1)=="content-length:" { size=$2+0 }
        tolower($1)=="content-type:" && tolower($2) ~ /^text\/|^application\/json/ { html=1 }
        END { if (size<1048576 || size>1073741824 || html) exit 1; printf "%.0f", size }
    ' "$tmp/headers"); then
        if ! status=$(curl "${args[@]}" --max-filesize 1024 -o "$tmp/$apk.sha256" -w '%{http_code}' "$url/$apk.sha256") ||
           [[ $status != 200 ]]; then
            continue
        fi
        if ! status=$(curl "${args[@]}" --max-time 300 --max-filesize 1073741824 -o "$tmp/$apk" -w '%{http_code}' "$url/$apk") ||
           [[ $status != 200 ]] || [[ $(wc -c < "$tmp/$apk") -ne $size ]] ||
           ! "$python_bin" scripts/release_checks.py verify-download "$tmp" "${MYTVB_BUILT_APK:-}"; then
            continue
        fi
        echo "PASS v$version version.json + $apk + SHA-256"
        exit 0
    fi
done
echo "FAIL v$version 版本信息或 APK 不可用，请检查 latest 的三个附件和摘要" >&2
exit 1
