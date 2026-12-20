#!/bin/bash
# Calibrates the live charge-current reading of the y2_adc module (isense_mv - vbat_mv) against the current that the
# charger is set to: steps through limits, waits, takes the median of N live reads, and prints it with the kernel's
# fuel gauge's current (I= of the last battery-thread line in dmesg) and its own sense-bat.
#   tools/y2-adc-calibrate.sh [limits...]      # default: 300 500 700 900 1100 -1 (a wall charger is needed above 500)
# Needs the charger in, y2_chargelimit and y2_adc loaded, SERIAL=... for adb -s. Restores the limit it found.
set -euo pipefail
adb=(adb); [ -z "${SERIAL:-}" ] || adb=(adb -s "$SERIAL")
limits=("$@"); [ ${#limits[@]} -gt 0 ] || limits=(300 500 700 900 1100 -1)
P=/sys/module/y2_chargelimit/parameters/ma
old=$("${adb[@]}" shell cat $P | tr -d '\r')
trap '"${adb[@]}" shell "echo $old > $P" >/dev/null' EXIT
printf '%-8s %-10s %-10s %-10s\n' limit gauge-I live-median sense-bat
for lim in "${limits[@]}"; do
    "${adb[@]}" shell "echo $lim > $P"
    sleep 20   # the battery thread applies the limit at its next tick, then the current settles
    out=$("${adb[@]}" shell '
A=/sys/module/y2_adc/parameters; B=/sys/class/power_supply/battery; i=0
while [ $i -lt 15 ]; do echo $(( $(cat $A/isense_mv) - $(cat $A/vbat_mv) )); sleep 1; i=$((i+1)); done
echo K $(( $(cat $B/ISenseVoltage) - $(cat $B/batt_vol) ))' | tr -d '\r')
    med=$(echo "$out" | grep -v K | sort -n | awk '{a[NR]=$1} END{print a[int((NR+1)/2)]}')
    kern=$(echo "$out" | awk '/^K/{print $2}')
    gi=$("${adb[@]}" shell dmesg | grep -o ',I=([0-9-]*)' | tail -1 | tr -d ',I=()\r' || true)
    printf '%-8s %-10s %-10s %-10s\n' "$lim" "${gi:-?}" "$med" "$kern"
done
