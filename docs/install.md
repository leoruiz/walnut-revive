# Install Frame OS on a stock frame

This takes about two hours the first time, most of it waiting. You need:

- The frame, its power supply and a **USB-A to USB-C data cable**. A C-to-C
  cable worked in Android but vanished in fastbootd on the tested Mac.
- A **wired USB mouse** and a USB-C OTG adapter or hub. The frame has no
  touchscreen; the mouse is the only way to reach Settings on stock software.
- A computer with Google's
  [platform-tools](https://developer.android.com/tools/releases/platform-tools)
  (`adb`, `fastboot`), plus [scrcpy](https://github.com/Genymobile/scrcpy)
  to see and click the frame's screen once LineageOS runs.
- The x86-64 Linux build machine from [build.md](build.md).
- Lenovo's January 14, 2022 userdebug recovery package
  `CD-3L501F_12_DUG_20220114_16G_ROW`. It's linked from the
  [XDA thread](https://xdaforums.com/t/cd-3l501f-lenovo-smart-frame-bootloader-firmware-adb-enable-gsi-info.4713822/).
  You only need `image/vbmeta_system.img` from it, SHA-256
  `7da39a5895f78906600849e70be77e489ebb3424e10a3db33e14a6a454a5618e`. It is
  Lenovo's file, so this repository can't include it.

**Everything on the frame is erased.** Your cloud photos are not affected.

The frame's controls are the touch keys **+**, **−** and **Star**, not phone
buttons, so generic "hold power and volume" recipes don't apply. No button
combination for fastboot is known. Every mode change below goes through `adb`
or `fastboot` over USB.

In the commands, set the frame's serial once:

```bash
adb devices -l           # note the serial
S=YOUR_FRAME_SERIAL
```

## 1. Turn on USB debugging (stock software)

1. Leave power connected. Put the OTG adapter and mouse in the frame's USB-C
   port under the rubber cover next to the power connector.
2. Move the pointer to the very top edge, hold the left button and drag down
   to open the shade. Click the gear.
3. In **About**, click **Build number** seven times. In **Developer options**,
   turn on **USB debugging** and **OEM unlocking**.
4. Swap the mouse for the computer cable. When the frame asks to allow USB
   debugging, click **Always allow** with the mouse. To do that you'll need
   the mouse on a hub alongside the cable, or a Bluetooth mouse paired in
   step 3. A hub between the computer and the frame is fine; don't plug the
   computer into a hub that the frame powers.

Record the stock build, in case you need it later:

```bash
adb -s $S shell getprop ro.build.display.id   # tested: USR_S1.1.4_20220127_16G_ROW
```

## 2. Unlock the bootloader

```bash
adb -s $S reboot bootloader
fastboot -s $S getvar product            # must be Walnut
fastboot -s $S flashing unlock
```

The screen stays blank in this mode. That's normal.

`flashing unlock` then waits for a confirmation it never shows. **Press the
Star key on the frame once** while the command is waiting; it returns `OKAY`.
The + key does nothing, it doesn't confirm by itself, and unplugging the
power while it waits leaves the frame locked. Don't press Minus and Star
together: that is Lenovo's reset combination.

```bash
fastboot -s $S getvar unlocked           # must be yes
```

The unlock wipes the frame on its next boot. You can stay in the bootloader
and go straight on to step 3; you'll turn USB debugging on in LineageOS
instead of in stock Android. An unlocked frame shows an unlocked-bootloader
warning at every boot. **OEM unlocking** is not needed again.

## 3. Install the plain LineageOS GSI

This first run exists only to back up the frame's own partitions in step 4.
A stock frame can't be read without root. Use the GSI you downloaded for
[build.md](build.md).

**Converting another frame on the same stock build?** Two frames on
`USR_S1.1.4_20220127_16G_ROW` had byte-identical `boot`, `recovery`,
`vbmeta`, `vbmeta_vendor` and `vendor` partitions. If step 1 printed the
same build as a frame you already backed up, you can skip the plain GSI.
Flash `vbmeta_system` as below, then your existing Frame OS image instead of
the GSI. Do step 4 on Frame OS before step 7, and compare the hashes with
the other frame's backups. If `vendor` differs, rebuild with this frame's
copy.

Write `vbmeta_system` from the **bootloader**:

```bash
adb -s $S reboot bootloader
fastboot -s $S getvar unlocked           # must be yes
fastboot -s $S --disable-verity --disable-verification flash vbmeta_system vbmeta_system.img
```

Switch to **fastbootd** (Android's userspace fastboot). It shows a menu;
leave it alone. Then delete the unused `product` partition so `system` can
grow, and write the GSI:

```bash
fastboot -s $S reboot fastboot
fastboot -s $S getvar is-userspace       # must be yes
fastboot -s $S delete-logical-partition product
fastboot -s $S flash system lineage-20.0-20251021-UNOFFICIAL-arm64_bvN.img
fastboot -s $S reboot
```

The system write takes 5–8 minutes. Don't touch power or USB. It may print
`Invalid sparse file format at header magic` first. That message is
harmless if every `Sending` and `Writing` line ends in `OKAY`.

If the computer can't see the frame in fastbootd, try the A-to-C cable on
another USB port.

## 4. Back up the frame's own partitions

LineageOS starts its setup wizard. Connect with `scrcpy -s $S` to see and
click the screen; skip Wi-Fi and the other optional steps. USB debugging is
already on and needs no confirmation on the frame.

**Check shared storage.** On the tested frame, the first GSI boot couldn't
mount shared storage:

```bash
adb -s $S shell 'echo ok > /sdcard/Download/t && cat /sdcard/Download/t && rm /sdcard/Download/t'
```

If that fails, do a factory reset from **Settings › System › Reset options ›
Erase all data**. Don't format partitions with `fastboot`. Afterwards the
frame boots straight into LineageOS again.

**Turn on Rooted debugging.** In **Settings › About**, click
**Build number** seven times. Then go to **Settings › System › Developer
options** and turn on **Rooted debugging**. Then:

```bash
adb -s $S root && adb -s $S wait-for-device
adb -s $S shell id                       # must show uid=0(root)
mkdir -m 700 frame-backup && cd frame-backup
for p in boot recovery vbmeta vbmeta_vendor; do
    adb -s $S exec-out cat /dev/block/by-name/$p > $p.img
done
adb -s $S exec-out cat /dev/block/mapper/vendor > vendor.img
for p in boot recovery vbmeta vbmeta_vendor; do
    echo "$p $(adb -s $S shell sha256sum /dev/block/by-name/$p | cut -d' ' -f1) $(sha256sum < $p.img | cut -d' ' -f1)"
done
echo "vendor $(adb -s $S shell sha256sum /dev/block/mapper/vendor | cut -d' ' -f1) $(sha256sum < vendor.img | cut -d' ' -f1)"
```

Each line must show the same hash twice. On the tested frame, `boot` and
`recovery` were 33,554,432 bytes, `vbmeta` and `vbmeta_vendor` 4,194,304
bytes and `vendor` 269,602,816 bytes. Keep these files with this frame;
**never flash one frame's backups onto another**. Leave Rooted debugging on
if you plan to do step 7.

## 5. Build and flash Frame OS

Copy `vendor.img` to the build machine as `vendor-backup.img` and follow
[build.md](build.md). Then flash the result from fastbootd:

```bash
adb -s $S reboot fastboot
fastboot -s $S getvar is-userspace       # must be yes
fastboot -s $S flash system frame-os-system.img
fastboot -s $S reboot
```

The first boot is slower. Android re-scans every package because the
build's version string changed, and Google Play's first start does extra
work. From the second boot on, the photo app should appear about 43 s after
the bootloader hands over (36 s after step 7).

Your data and Rooted debugging carry over. If shared storage fails again
(see the check in step 4), reset as described there.

## 6. Set up the frame

Use `scrcpy -s $S`. The frame shows a pattern until a photo app is installed.
Then two dim icons appear in the bottom-right corner: **Open photos** and
**Frame settings**.

1. **Wi-Fi and time:** connect Wi-Fi in **Settings › Network & internet**.
   In **Settings › System › Date & time**, set the time zone.
2. **Google:** open **Play Store** from **Settings › Apps** (there is no app
   drawer), sign in and install your photo app. [Fotoo](https://play.google.com/store/apps/details?id=com.bo.fotoo)
   is the default; set it up and buy Premium there if you want it. The
   controller grants it location and photo access, so it doesn't ask.
3. **Frame settings:** open it from the Frame Home icon or with
   `adb -s $S shell am start -n app.ruiz.framecontroller/.FrameActivity`.
   - If **Turn on buttons and gestures** shows, select it and enable
     **Frame buttons and gestures**. The controller also re-enables this at
     every boot.
   - **Photo app** picks the app that Star, unlock and the schedule open.
   - **Schedule:** open it, turn on **Sleep on a schedule**, set the sleep
     and wake times, wake days and time zone, then **Save**. Turn off the photo app's own sleep schedule so the
     two don't fight.
   - **Remote control:** see [controller.md](controller.md#lan-remote).
4. **Rotation:** with **Auto-rotate** on, the picture follows the frame when
   you turn it.

If a swipe lock screen appears, turn it off with
`adb -s $S shell locksettings set-disabled true`. The screen sleeps after a
minute; wake it with `Cmd`/`Ctrl`+`P` in scrcpy. Within minutes of sign-in,
Play services updates itself, and the frame needs about 4 minutes to compile
the update. Until then, apps that use Google services won't open, and
restoring a purchase hangs. Wait for it to finish rather than reinstalling
anything.

When you're done, turn **Rooted debugging** off (unless you continue with
step 7). Don't run `pm uninstall-system-updates app.ruiz.framecontroller`: it
erases the controller's settings and turns off its key service.

## 7. Optional: precompile SELinux for a 7 s faster boot

At every boot, init compiles the SELinux policy, which takes about 7 s on
this CPU. Android can instead load a precompiled policy from the vendor
partition. It does so only while the system policy matches the one the
precompiled copy was built from. This step builds that copy on the frame and
adds it to a re-signed copy of the frame's own vendor image. A later Frame OS
build with an unchanged policy keeps using it; a changed policy is detected
and compiled at boot as before, so the frame never loads a mismatched policy.

The compiler must run on the frame with root:

```bash
adb -s $S root && adb -s $S wait-for-device
adb -s $S shell secilc /system/etc/selinux/plat_sepolicy.cil -m -M true -G -N -c 30 \
    /system/etc/selinux/mapping/29.0.cil /system/etc/selinux/mapping/29.0.compat.cil \
    /system/system_ext/etc/selinux/system_ext_sepolicy.cil \
    /system/system_ext/etc/selinux/mapping/29.0.compat.cil \
    /vendor/etc/selinux/plat_pub_versioned.cil /vendor/etc/selinux/vendor_sepolicy.cil \
    -o /data/local/tmp/precompiled_sepolicy -f /sys/fs/selinux/null
adb -s $S pull /data/local/tmp/precompiled_sepolicy
adb -s $S shell rm /data/local/tmp/precompiled_sepolicy
adb -s $S unroot
```

`29.0` is the vendor's policy version on the tested firmware. If
`adb shell cat /vendor/etc/selinux/plat_sepolicy_vers.txt` prints another
version, use that version in the three mapping file names.

On the build machine:

```bash
bash image/build-vendor.sh frame-os-system.img vendor-backup.img precompiled_sepolicy \
    ~/walnut/avbtool.py ~/walnut/frame-avb.pem vendor-out
```

It writes `vendor-out/vendor.img` and `vendor-out/vbmeta_vendor.img`. Flash
`vbmeta_vendor` from the **bootloader** (fastbootd refuses it) and `vendor`
from **fastbootd**:

```bash
adb -s $S reboot bootloader
fastboot -s $S flash vbmeta_vendor vendor-out/vbmeta_vendor.img
fastboot -s $S reboot fastboot
fastboot -s $S flash vendor vendor-out/vendor.img
fastboot -s $S reboot
```

Turn **Rooted debugging** off afterwards.

To undo, flash your backed-up `vbmeta_vendor.img` and `vendor.img` the same
way.

## Measuring boot time

`tools/measure-boot.sh` reboots the frame and prints Android's boot
milestones and the moment the photo app appeared, in seconds since the
kernel started:

```bash
ADB="adb -s $S" tools/measure-boot.sh boot-log
```

## If something goes wrong

- **The frame doesn't finish booting.** `adb` usually comes up during boot,
  because USB debugging is always on in Frame OS. Use `adb -s $S reboot
  fastboot` and flash a previous image, or the plain GSI. If you did step 7,
  flash your vendor backups (above) first.
- **Photos don't open.** Frame Home shows "Couldn't open" with the app name,
  and both icons. Use **Frame settings › Photo app** or reinstall the app from
  Play.
- **Swipes or Star stopped working.** Reboot; the controller re-enables its
  key service at boot. Check the toggles under **Frame settings › Buttons
  and gestures**.
- **Returning to Lenovo's software** needs Lenovo's Windows factory-restore
  package from the XDA thread. It is not part of this project, and its
  low-level recovery path was not tested here.

Never write `preloader`, `lk`, `nvram`, `nvdata`, `persist`, `proinfo` or
`protect*`. Those partitions hold this frame's identity and calibration.
