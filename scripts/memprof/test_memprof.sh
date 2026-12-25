#!/usr/bin/env bash
# 不连接设备，用固定的多进程样本验证检查点、路径空格和设备选择。
set -eu
cd "$(dirname "$0")"
tmp=$(mktemp -d "${TMPDIR:-${TEMP:-/tmp}}/memprof.XXXXXXXX")
export MEMPROF_OUT="$tmp/test run"
if command -v cygpath >/dev/null; then MEMPROF_OUT=$(cygpath -am "$MEMPROF_OUT"); fi
run="$MEMPROF_OUT/app-1"
mkdir "$MEMPROF_OUT"
mkdir "$run"
trap 'rm -f "$tmp/fake" "$run/checkpoints.csv" "$run/cp_01_round_5.txt" "$MEMPROF_OUT/current"; rmdir "$run" "$MEMPROF_OUT" "$tmp"' EXIT
printf 'RUN=%s\nPKG=com.test\n' "$run" > "$MEMPROF_OUT/current"
cat > "$tmp/fake" <<'STUB'
#!/usr/bin/env bash
[[ $1 == -s && $2 == sample ]] || exit 1
shift 2
case "$*" in
  get-state) echo device ;;
  'shell logcat '*)
    echo 'player_state main=created'
    echo 'player_state main=released reason=enter_kid_mode'
    echo 'player_state preview=created'
    ;;
  'shell pidof com.test') echo 123 ;;
  'shell cat /proc/123/status') echo 'Threads: 45' ;;
  'shell dumpsys activity activities') echo 'mResumedActivity: ActivityRecord{123 u0 com.test/.Main }' ;;
  'shell dumpsys meminfo com.test')
    echo '** MEMINFO in pid 124 [com.test:web] **'
    echo ' TOTAL: 400'
    echo '** MEMINFO in pid 123 [com.test] **'
    echo ' Java Heap: 200'
    echo ' Native Heap: 250'
    echo ' Graphics: 300'
    echo ' TOTAL PSS: 900'
    echo ' Views: 10  ViewRootImpl: 2'
    echo ' Activities: 1  WebViews: 0'
    ;;
  *) exit 2 ;;
esac
STUB
chmod +x "$tmp/fake"
ADB="$tmp/fake" SER=sample bash memprof.sh round 5 0
awk -F, 'NR==2 {ok=($2=="round_5" && $7==200 && $8==250 && $11==300 && $14==900 && $15==1300 && $16==10 && $19==1 && $21==45 && $22=="released" && $23=="unknown" && $24=="created" && $25==123 && $26=="0" && $4=="com.test/.Main" && $9=="unknown" && $20=="0")} END {exit !ok}' "$run/checkpoints.csv"
