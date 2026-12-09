# How it works

Frame OS is the public LineageOS 20 GSI (Android 13,
`lineage-20.0-20251021-UNOFFICIAL-arm64_bvN`) with the changes below. Lenovo's
kernel, boot image and vendor partition stay as they shipped. Only the
`system` partition is replaced, plus, optionally, the SELinux addition to
vendor.

`image/build-system.py` applies every change in one pass. It checks the
GSI's exact text before each edit and fails if anything upstream differs.
Afterwards it verifies each written file's mode, owner and SELinux label.

## Hardware in brief

- MediaTek MT8167: four Cortex-A35 cores at 1.5 GHz, 2 GB RAM, 16 GB eMMC.
- Stock Android 10 vendor, January 2022 kernel. It's a Treble device with
  dynamic partitions inside `super`.
- Touch keys (+, −, Star) and their backlight on an `as9061d` chip at I²C
  `1-0011`. The hand-gesture sensor is a separate Broadcom APDS-9500 at
  `0-0073`; it can also act as a proximity sensor, but only one mode at a
  time, and Lenovo's stock service switched modes through
  `/dev/apds_ps_dev`. Proximity reacts to a hand within about 10–15 cm, not
  to a person walking up. Frame OS keeps it in gesture mode while the screen
  is on and switches it to proximity while off, for
  [reach-to-wake](controller.md#wake-by-reaching). Wi-Fi and
  Bluetooth come from MediaTek.
- Ambient light sensor: a ROHM BH1749 RGB sensor at I²C `0-0038`, exposed to
  Android as a standard light sensor (lux only). It works with the stock
  kernel: a lamp moved it from about 1 to 22,700 lux. Frame OS drives
  Android's automatic brightness from it with Lenovo's own lux-to-brightness
  curve from stock `framework-res.apk` (see
  [Automatic brightness](#automatic-brightness)).
- Accelerometer (Kionix KXTJ2): Android's auto-rotate works as is.
- Two 2 W speakers behind a TI TAS5782M amplifier: they work as is. The
  GSI's Bluetooth can be switched to receive audio, but these speakers make
  a poor Bluetooth speaker, so Frame OS keeps the normal sending role.
- Microphone: a TI TLV320AIC3101 codec and a Realtek RT5680 voice chip. It
  stays silent until the RT5680 is initialised by writing `r` to
  `/sys/devices/platform/soc/1100b000.i2c/i2c-2/2-002d/codec_reset_init` as
  root, which stock did at every boot. Frame OS doesn't, so the microphone
  is off; see [Turning the microphone on](#turning-the-microphone-on).
- No battery, camera, cellular radio or touchscreen.

## Turning the microphone on

Frame OS leaves the microphone off because nothing on the frame uses it. The
hardware works once the RT5680 is initialised, and that has to happen after
every boot.

To try it on a running frame, with **Rooted debugging** on in Developer
options:

```sh
adb root
adb shell 'printf r > /sys/devices/platform/soc/1100b000.i2c/i2c-2/2-002d/codec_reset_init'
adb shell cat /sys/devices/platform/soc/1100b000.i2c/i2c-2/2-002d/is_dsp_mode   # Y
adb unroot
```

The kernel logs `rt5680_codec_reset_init_store ... reset and init rt5680`.
On the reference frame, claps and speech then registered on both the `MIC` and
`VOICE_RECOGNITION` sources. It lasts until the next reboot. The ordinary
`shell` user can't write the file: SELinux denies it (`sys_mic_file`).

To turn it on permanently, add this line to the end of
`image/walnut/walnut-on-boot.sh` and rebuild the image:

```sh
printf r > /sys/devices/platform/soc/1100b000.i2c/i2c-2/2-002d/codec_reset_init
```

That script runs as root after boot under the same permissive label as the
other Frame OS fixes. The line was tested over root ADB, not yet from the
script, so check `is_dsp_mode` after the first boot. Apps still need the
normal microphone permission. Stock Lenovo firmware played
`system/media/mictest-48k-2ch.wav` before this write; it isn't needed.

## Boot time

Times are a normal reboot to the photo app's main screen, measured in kernel
uptime. The bootloader adds about 12 s before that. Each row is the image
after adding that change, measured on the reference frame.

| Change | Photo app shown |
|---|---|
| Plain GSI with Google Play and radio trim | 60.7 s |
| Precompiled SELinux policy, no boot animation | 49.9 s |
| Walnut `rw-system.sh` | 46.1 s |
| Init trim | 45.1 s |
| Package trim, LineageOS notices off | 42–43 s |
| Audio trigger trim | 42–43 s |
| Overlay trim | 40–41 s |
| 64-bit-only framework | 37–38 s |
| LineageOS Profiles removed | 37–39 s |
| Frame Home built in | 36–36.5 s |
| Current image (`build-system.py`) | 35.3–36.6 s |

Without the optional precompiled policy, add about 7 s.

Stock Lenovo software took about 30 s, on a lighter Android 10 build.

## The changes

### SELinux compiled ahead of time (optional vendor step)

On a GSI, first-stage init compiles the system and vendor SELinux policy at
every boot. That takes about 7 s on this CPU. Android skips the compile when
the vendor partition has `precompiled_sepolicy` and that file's recorded
system and system_ext policy hashes match the running system. Our system
policy differs from the vendor's original, so the policy is compiled once on
the frame and added to its vendor image. That image is then re-signed and a
new `vbmeta_vendor` is written.

If a future image changes the system policy, the hashes don't match and init
compiles at boot as before. The frame is never stuck with a stale policy;
it only loses the 7 s.

`build-vendor.sh` changes exactly two files in the vendor image (the policy
and its two hash files) and checks the whole tree against the backup. It
keeps the original AVB salt and properties. Tested on the reference frame,
it reproduced the flashed vendor images byte for byte.

### No boot animation

`debug.sf.nobootanimation=1`. Once init got faster, the boot animation was
still running when the photo app started, holding about 1.3 GB of the 2 GB
RAM. The screen shows Frame Home's pattern instead.

### `rw-system.sh` for this device

phh's generic `rw-system.sh` spent about 6 s at early boot. It probes for
about 200 other devices with `getprop | grep` pipelines. A traced run on
Walnut showed which of its effects actually applied. `image/walnut/rw-system.sh`
does only those, in the same order, and nothing else. The `post-fs-data`
stage went from 10.2 to 6.1 s.

### Init trim

- phh's `vndk.rc` restarts SurfaceFlinger when `ro.sf.lcd_density` is set.
  The vendor always sets it, so this fired at every boot. SurfaceFlinger's
  restart also restarted zygote, netd, audio, camera and wificond.
- phh's `watchdogd-gsi` raced the vendor's own watchdog daemon.
- Two triggers re-ran at every boot. The Bluetooth-audio one restarted
  audioserver and the audio HALs. The Xiaomi double-tap one ran a blocking
  command for a device node Walnut lacks. `rw-system.sh` sets the audio
  result directly instead, before audio starts. TrebleApp's Bluetooth audio
  toggles no longer have an effect.
- BoringSSL's power-on self tests are removed (32- and 64-bit, at early init
  and again after APEX activation). dm-verity still covers the libraries.

### Package and overlay trim

When the user unlocks, Android prepares app data for every installed
package, and a fallback screen stays up meanwhile. `remove.list` deletes 101
unused paths:

- Apps: camera, calendar, clock, music, calculator, recorder, wallpapers.
- Phone, contacts, messaging, browser, gallery, print, NFC and SIM apps.
- Theme, icon, font, display-cutout and navigation-bar variants.
- Radio helpers.
- OPPO/OnePlus fingerprint services.
- LineageOS Profiles.

Packages went from 200 to 114, and unlock preparation from 3.1 to 1.5 s.

phh ships 457 per-device overlay APKs. On Walnut, 26 apply; the others name
another phone's properties and are never installed. Even so, zygote and
system_server opened all 457 at every boot: 641 ms in zygote alone, found
with a Perfetto boot trace. `overlay-trim.list` removes 431 of them, and the
builder asserts the 26 in `overlay-keep.list` remain. The enabled overlays
are identical before and after.

`frame-no-telephony.xml` declares that the frame has no telephony. Apps and
Play then don't expect a phone.

`as9061d_key.kl` maps the front keys. The GSI's generic layout leaves Star
(scan code 255) unmapped, and Android drops an unmapped key while the screen
is off, so Star could not wake the frame. The layout marks Star as a wake key
and keeps the volume keys. Frames flashed before this file existed can load
the same file from `/data/system/devices/keylayout/` (root, then reboot).

### 64-bit-only framework

The second, 32-bit zygote spent 3.6 s preloading during startup. It served
only WebView, which also ships 64-bit code. The builder deletes
`zygote_secondary`, and `rw-system.sh` sets the ABI lists to `arm64-v8a`
only.

Android re-derives each app's ABI only on an upgrade boot. This build detects
upgrades by `ro.build.version.incremental`, so the builder appends
`.walnut64` to it. Without that, WebView stays 32-bit and its renderer
cannot start. Consequence: **apps with only 32-bit native code can't run**.

### LineageOS Profiles removed

Its service blocked system_server's main thread about 0.9 s while querying
Wi-Fi. `walnut-on-boot.sh` hides the Profiles settings page, which would
crash without the service.

### Frame Home and the Frame Controller

The controller is built into `/system/product/app/FrameController`,
platform-signed. Its Home screen is *direct-boot aware*: it can run before
the user unlock. Android's "finishing boot" fallback screen therefore never
runs; that saved about 2 s of CPU. Frame Home shows a pattern, then opens the
photo app as soon as the unlock completes.

A direct-boot-aware Home changes which Home candidates exist before unlock,
so Android drops any saved "always use" choice. `walnut-on-boot.sh` disables
the stock launcher so Frame Home is the only Home. Recover it with
`adb shell pm enable com.android.launcher3`.

See [controller.md](controller.md) for its features.

### Google Play built in

The image includes LiteGapps' Android 13 ARM64 "lite" payload, unpacked into
`/system/product` and `/system/system_ext`: Play Store, Play services and
Services Framework. It needs no Magisk, no root and no recovery. The builder
also grants Play services its Bluetooth permissions in advance; the frame
can't answer a runtime prompt.

The Play Store comes from MindTheGapps instead: the same release and Google
signature, but LiteGapps' copy contains only 32-bit native code. The image
has no 32-bit app runtime ([64-bit-only framework](#64-bit-only-framework)),
so Android refuses that copy on a fresh install and the Play Store is simply
missing. A frame that already had a newer Play Store update in `/data` hides
the problem. The builder rejects any app whose only native code is 32-bit.

### LineageOS notices off

At every boot, LineageOS posts "Discover Trust" until it is opened. After
that, it warns that the build uses public test keys. `walnut-on-boot.sh`
sets the two LineageOS settings that silence both, 60 s after boot. They
live in `/data`, so after a data reset the first boot still shows the
prompt once. SELinux and verity stay enforcing; only the notices go.

### Key lights

`frame-led` is a small static helper. It runs as its own SELinux domain
(`frame_led.cil`, added to the system policy) with just enough access to
send the key-backlight command to `/dev/as9061d` and to switch and read the
gesture sensor. The controller asks it over a socket to light the keys
after a press or swipe, and to watch for a hand while the screen is off.

For a watch, `frame-led` switches the APDS-9500 to proximity with
`ioctl(/dev/apds_ps_dev, 5, 1)` (`6, 1` is gesture mode; an argument of 0
fails with EPERM). It reads `ps_raw_data` from the sensor's `showvip` file
once a second, after setting the LED current to `02`. Glass reflection
grows with the current: with nothing in front, the sensor reads 0x65–0x69 at
the kernel's 0x0f and 0x44 at the gesture setting 07, so the first 0.6.4
build, which left the current at 0x0f, woke the frame on every watch. At 02
the empty room reads 0x00–0x13, a person walking past at most 0x24, a hand
at 10–15 cm 0x42–0x60 and at 5 cm 0xA0 or more, so 0x40 or more counts as
near. The controller starts a watch 10 s after the screen turns off, so the
hand that just put the frame to sleep has moved away. Two near readings in a
row answer the controller, and any hangup ends the watch; either way the
sensor goes back to gesture mode. Proximity mode raises no interrupt or
input event on this kernel, hence the polling and the controller's wake
lock (the frame otherwise suspends with the screen off). Lenovo's
`tsensor.default.so` likewise only switches modes; it has no detection code.

### Gesture sensor LED

The hand-gesture sensor (an APDS-9500 at I²C `0-0073`) shines an infrared
LED through the front glass. Lenovo's kernel sets its current (register
0x32) to 0x0f, and the glass reflects enough of that light to blind the
sensor: on the reference frames it missed most swipes. At 0x07 it caught
nearly every swipe, from close up to about 20 cm, in both orientations.
The 2020 kernel source records 7 ("~100 mA") as the driver's default, though
its register tables write 0x15.

`rw-system.sh` writes `07` to `/sys/bus/i2c/devices/0-0073/led_current` at
boot and hands the file to the `system` user. The kernel resets the register
to 0x0f whenever the sensor changes mode (its sleep watchdog just suspends
and resumes it), so `frame-led` writes the current each mode needs after every switch:
`02` for proximity and `07` for gestures. The boot write can't go in an init `.rc` file: the policy has
`neverallow init sysfs:file { open write }`. `rw-system.sh` runs as
`phhsu_daemon`, which may write it.

The sensor reports each swipe as a scan code, fixed to the sensor rather
than the screen. With the frame upright in portrait, a hand moving right is
249, left 250, up 251 and down 252. The controller turns these into arrow
keys for the current rotation and drops the sensor's echo of a returning
hand (see [controller.md](controller.md#keys-and-lights)).

### Auto-rotate and automatic brightness on by default

The `FrameDefaults` overlay turns on accelerometer rotation and automatic
brightness for a fresh data partition, so the picture follows the frame's
orientation and the room's light. An existing data partition keeps its
setting; switch it in Frame settings or with the LAN `auto_brightness`.

### Automatic brightness

The GSI doesn't declare automatic brightness for this device, so Android
never assigned the light sensor. The static `FrameFramework` overlay
(`image/framework-overlay`) puts back Lenovo's stock values from
`framework-res.apk`: the lux levels 5–290 mapped to backlight 9–235,
brightening and darkening thresholds of 10% and 20%, 3 s debounce each way,
a 250 ms sensor rate, and minimum, default and maximum brightness of 9, 102
and 235. It must be in the image: an overlay installed later in `/data`
resolves, but the display manager reads these values before such overlays
apply. Check with `dumpsys display`: `mUseSoftwareAutoBrightnessConfig=true`
and a `LIGHT` sensor in `mLightSensor`.

### USB debugging always on

The GSI sets `ro.adb.secure=0` and the image keeps
`persist.sys.usb.config=adb`. USB debugging survives a data reset and never
asks for authorization: the frame can't answer the prompt, and losing it
would remove the recovery path. **Anyone with physical USB access has
control of the frame.** Rooted debugging stays off unless you turn it on.

## Gotchas found along the way

- **Package cache and clock resets.** On `eng.` builds, the package manager
  wipes `/data/system/package_cache` when the cache folder is older than
  `/system/framework`. The reference frame's clock reset on the first boot
  after a flash. After a reset, Android's clock starts at the newest of the
  build date and `/system`'s timestamp. The GSI dates `/system/framework`
  46 minutes after `/system`, so a cache written right after a clock reset
  looked "old" and was wiped on the next boot (+2.5 s). The builder sets
  `/system/framework`'s timestamp equal to `/system`'s.
- **Replacing a system APK.** The package cache reuses a parsed app while
  the app's *directory* is older than the cache entry, even if the APK
  changed. The builder stamps the build time on every directory and file it
  adds.
- **Never run `pm uninstall-system-updates app.ruiz.framecontroller`.** It
  wipes the controller's data, which holds LAN pairing and the schedule.
  Android also disables its key service. Install controller updates with
  `adb install -r`.
- **Rolling back to an image without `.walnut64`** is another upgrade boot,
  and WebView goes back to 32-bit.
- **System verity stays on** even though `vbmeta_system` was flashed with
  `--disable-verity`. The vendor's fstab verifies `system` against the
  image's own signed footer (`avb_keys`), which is why the image is signed.
  An unlocked frame accepts any key.

## Tried and rejected

- AOT compilation of System UI and the controller: no measurable gain.
- `config_checkWallpaperAtBoot=false`: didn't move boot completion. System
  UI's own startup, CPU-bound at about 4 s, is the limit.
- Key Mapper and Magisk: replaced by the built-in controller and LiteGapps.
  Neither is needed.

Remaining known costs: zygote class preload (about 4 s), System UI startup
(about 4 s) and the vendor's Bluetooth driver load (0.9 s).
