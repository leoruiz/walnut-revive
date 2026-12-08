#!/bin/bash
# Reboot the frame and report when the photo app's main screen appears, in
# seconds of kernel uptime (the bootloader adds about 12 s before that).
# Usage: ADB="adb -s SERIAL" measure-boot.sh OUTDIR [ACTIVITY]
# ACTIVITY defaults to Fotoo's photo screen. Works without Rooted debugging.
set -euo pipefail
out=${1:?usage: measure-boot.sh OUTDIR [ACTIVITY]}
activity=${2:-com.bo.fotoo/.ui.home.FTHomeActivity}
read -r -a adb <<<"${ADB:-adb}"
mkdir -p "$out"
"${adb[@]}" reboot
sleep 8
"${adb[@]}" wait-for-device
for _ in $(seq 180); do
    "${adb[@]}" shell dumpsys activity activities 2>/dev/null | grep -q "topResumedActivity=.*${activity#*/}" && break
    sleep 1
done
sleep 10
"${adb[@]}" logcat -b all -d -v monotonic >"$out/logcat.txt"
grep -E 'boot_progress_(start|system_run|pms_ready|ams_ready|enable_screen)|wm_set_resumed_activity' "$out/logcat.txt" \
    | grep -v avc | awk '{print $1, $5, $6}' | cut -c1-110
grep -E 'am_anr|ANR in|Wiping cache directory' "$out/logcat.txt" | head || true
