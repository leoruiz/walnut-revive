#!/system/bin/sh
# Frame OS replacement for phh rw-system.sh on the Lenovo Smart Frame (Walnut,
# MT8167, stock Android 10 vendor). The generic script spent ~6 s at post-fs
# probing ~200 other devices with getprop|grep pipelines. These are exactly the
# effects it had on Walnut (sh -x trace, 2026-12-07); see docs/how-it-works.md.
# Dropped: libmtk-ril AT+EAIC patch (vendor.ril-daemon-mtk is disabled here),
# the unused keylayout copy, and probes that only failed on missing paths.
setprop sys.usb.ffs.aio_compat true
setprop persist.adb.nonblocking_ffs false
mkdir -p /mnt/phh/
mount -t tmpfs -o rw,nodev,relatime,mode=755,gid=0 none /mnt/phh || true
mkdir /mnt/phh/empty_dir
setprop ro.keymaster.mod 'AOSP on ARM64'
# Stock boot image header (Android 10, SPL 2020-04-01), as phh derived them.
setprop ro.keymaster.xxx.release 10
setprop ro.keymaster.xxx.security_patch 2020-04-01
setprop ro.keymaster.xxx.vbmeta_state unlocked
setprop ro.keymaster.xxx.verifiedbootstate orange
setprop ro.keymaster.brn Android
mount -o bind /system/phh/empty /system/etc/permissions/android.hardware.fingerprint.xml
setprop persist.sys.phh.radio.force_cognitive true
setprop persist.sys.radio.ussd.fix true
setprop ctl.stop console
dmesg -n 1
resetprop_phh service.adb.root 0
setprop sys.usb.all_controllers "$(ls /sys/class/udc | tr ' ' ',')"
resetprop_phh ro.bluetooth.library_name libbluetooth.so
setprop vendor.display.res_switch_en 1
resetprop_phh ro.control_privapp_permissions log
[ -d /mnt/vendor/persist ] && mount /mnt/vendor/persist /persist
setprop ro.surface_flinger.use_color_management false
setprop debug.phh.props.omposer-service vendor
resetprop_phh ro.config.media_vol_steps 25
resetprop_phh ro.config.media_vol_default 8
# What phh-prop-handler.sh applied for persist.bluetooth.system_audio_hal.enabled
# =true. The vndk.rc trigger for it re-fired at every boot and restarted
# audioserver and the audio HAL; setting the result here, before audio starts,
# avoids the restart and holds after a data reset.
setprop persist.bluetooth.bluetooth_audio_hal.disabled false
setprop persist.bluetooth.a2dp_offload.disabled true
resetprop_phh ro.bluetooth.a2dp_offload.supported false
# 64-bit-only framework. Walnut has no 32-bit-only app; the 32-bit zygote cost
# ~3.5 s of CPU at boot (SecondaryZygotePreload) plus a 32-bit WebView relro.
# init.zygote64_32.rc no longer defines zygote_secondary in this image.
resetprop_phh ro.product.cpu.abilist arm64-v8a
resetprop_phh ro.product.cpu.abilist32 ''
# Gesture sensor (APDS-9500) IR LED. Lenovo's kernel drives it at 0x0f, and the
# glass reflects enough of it to blind the sensor to most swipes; 0x07 sees
# nearly every one. The kernel rewrites it on every sensor mode change, so the
# frame-led helper (user system), which switches to proximity mode for
# reach-to-wake, owns it from here and restores 07 after each switch back.
# init may not write sysfs, so this runs here. See docs/how-it-works.md.
LED=/sys/bus/i2c/devices/0-0073/led_current
[ -e $LED ] && echo 07 > $LED && chown system:system $LED
exit 0
