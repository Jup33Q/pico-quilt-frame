#!/bin/bash
# Closed-loop head-pose injection for M1.2/M1.3 evidence.
# Usage: ./inject-pose.sh <targetYawDeg> <targetPitchDeg> [retries]
# Reads the latest QuiltFrame POSE log line (yaw/pitch are deltas from
# calibration), injects the residual via `pico-cli capture camera move`
# (relative increments), re-reads, repeats until converged (<= retries).
set -u
ADB="$HOME/Library/Android/sdk/platform-tools/adb"
DEV="emulator-5554"
TY="$1"; TP="$2"; MAX="${3:-4}"

get_pose() {
  "$ADB" -s "$DEV" logcat -d | grep "QuiltFrame: POSE" | tail -1
}

for i in $(seq 1 "$MAX"); do
  line="$(get_pose)"
  yaw="$(echo "$line" | sed -n 's/.* yaw=\([+-][0-9.]*\).*/\1/p')"
  pitch="$(echo "$line" | sed -n 's/.* pitch=\([+-][0-9.]*\).*/\1/p')"
  if [ -z "$yaw" ]; then echo "no POSE line yet"; sleep 2; continue; fi
  yaw="${yaw#+}"; pitch="${pitch#+}"
  read -r dh dv conv < <(awk -v ty="$TY" -v tp="$TP" -v y="$yaw" -v p="$pitch" 'BEGIN{
    dh=ty-y; dv=tp-p;
    ad=(dh<0?-dh:dh)+(dv<0?-dv:dv);
    printf "%.2f %.2f %s\n", dh, dv, (ad<=0.8?"yes":"no")
  }')
  echo "iter $i: current yaw=$yaw pitch=$pitch → dh=$dh dv=$dv conv=$conv"
  if [ "$conv" = "no" ]; then
    pico-cli capture camera move --horizontal "$dh" --vertical "$dv" >/dev/null 2>&1
    sleep 3
  else
    echo "converged (|dh|+|dv| <= 0.8)"
    break
  fi
done
echo "final: $(get_pose)"