# walnut-revive

Revive the Lenovo Smart Frame (CD-3L501F, codename Walnut) as a fast photo
frame. Lenovo's photo service and app are gone. This recipe replaces the
frame's Android 10 system with LineageOS 20 (Android 13), Google Play and a
small controller, then runs any photo app from the Play Store. It was built
for [Fotoo](https://play.google.com/store/apps/details?id=com.bo.fotoo).

**Already have a converted frame?** Open the
[Owner's Guide](https://leoruiz.github.io/walnut-revive/) for first-time
Wi-Fi/photo setup, hand gestures, blue-border Control Mode, reach to wake,
and the sleep schedule.

**This repository contains build scripts and documentation only.** It
contains no system images, Lenovo files, Google apps or signing keys. You
download the public inputs, check their pinned hashes and build your own image.

## What you get

- Power on to photos in about 36 s after the bootloader hands over (about
  48 s from the power button). Without the optional SELinux step it's about 7 s
  longer.
- Star opens the photo app. A hand swipe across the front changes photos, with
  direction corrected for rotation.
- Press Star twice for control mode: swipes, + and − operate any screen, such
  as the photo app's settings, without a computer.
- The photo app gets location and photo permissions without a prompt.
- The screen turns off and on at set times.
- The touch-key lights work.
- An optional encrypted LAN remote for status, next/previous, arrow keys,
  sleep/wake, brightness, volume and the schedule.
- A Home screen that shows a pattern until the photo app appears. If the app
  fails to open, two icons appear: **Open photos** and **Frame settings**.

## Before you start

- **This erases the frame.** Unlocking the bootloader wipes it, and you cannot
  return to Lenovo's software without a Windows factory-restore tool.
- **USB is fully trusted.** Any computer plugged into the frame's USB port gets
  an adb shell without a prompt. The frame has no touchscreen to approve one,
  and this keeps a recovery path open. Keep the frame where you trust whoever
  can reach its back.
- **64-bit apps only.** The 32-bit app runtime is removed to save 3–4 s of
  boot time. Apps that ship only 32-bit code will not run.
- **Bluetooth scanning crashes** on this hardware with stock LineageOS. An
  optional patched Bluetooth library fixes the crash but needs a full Android
  source build (see [bluetooth/](bluetooth/)). Without it, Bluetooth mice
  and speakers cannot be paired.
- **Tested on one frame** with build `USR_S1.1.4_20220127_16G_ROW`. Other
  firmware versions may differ; the guide says where to check.
- LineageOS GSIs are signed with public test keys and receive no security
  updates on this device. Treat the frame as an appliance, not a browser.

## Steps

1. [Install](docs/install.md): unlock the frame, run the plain LineageOS GSI
   once to back up the frame's own partitions, then
   [build](docs/build.md) and flash Frame OS on an x86-64 Linux machine (a VM
   is fine). Sign in to Google Play and install the photo app.
2. Optional: [precompile SELinux](docs/install.md#7-optional-precompile-selinux-for-a-7-s-faster-boot)
   for about 7 s faster boots.

[How it works](docs/how-it-works.md) explains every change in the image and
why. [Frame Controller](docs/controller.md) covers the schedule, keys and LAN
remote.

## License

Apache License 2.0. See [LICENSE](LICENSE) and [NOTICE](NOTICE). Lenovo and
Smart Frame are trademarks of Lenovo. This project is not affiliated with
Lenovo, Google, LineageOS, LiteGapps or Fotoo.
