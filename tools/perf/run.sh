#!/usr/bin/env bash
set -euo pipefail
mkdir -p perf-results
python3 tools/perf/server.py >/dev/null 2>&1 &
server=$!
adb reverse tcp:8765 tcp:8765
adb shell wm size 720x1600
adb shell wm density 300
adb shell settings put system peak_refresh_rate 60.0
adb shell settings put system min_refresh_rate 60.0
adb shell svc wifi disable
adb shell svc data disable
adb logcat -v brief VibesPerf:I AndroidRuntime:E ActivityTaskManager:I '*:S' > perf-results/events.log &
reader=$!
trap 'kill "$server" "$reader" || true; tail -50 perf-results/events.log' EXIT
./gradlew :macrobenchmark:connectedBenchmarkAndroidTest -PvibesPc=true --build-cache --no-configuration-cache
adb pull /data/local/tmp/vibes-pss perf-results/pss
adb pull /data/local/tmp/vibes-open perf-results/open
cat perf-results/{open,pss}
find macrobenchmark/build -name '*benchmarkData.json' -exec cp {} perf-results/metrics.json \;
test -s perf-results/metrics.json
if test -f tools/perf/report.py; then python3 tools/perf/report.py; fi
