# Frame Controller

`app.ruiz.framecontroller`, built into Frame OS at
`/system/product/app/FrameController` and signed with the platform key (see
[build.md](build.md#why-the-platform-test-key)). It's the frame's Home
screen, hardware-key handler, screen schedule and optional LAN remote. Source
is in [`controller/`](../controller); `controller/build.sh` runs its unit
tests and builds it.

## Frame Home

At boot, Frame Home shows a bundled pattern until the photo app covers it. It
opens the photo app as soon as Android finishes the user unlock. If Home is
still visible 5 s later, two dim icons appear in the bottom-right corner:
**Open photos** and **Frame settings**. If the photo app can't be opened,
"Couldn't open" and the app's name appear with the icons at once. The icons
are the way back in when the photo app is stuck, so they can't be turned off.

## Photo app

The controller opens one photo app at unlock, on schedule wake, from Star and
from the LAN `open` and `wake` commands. **Frame settings › Photo app** lists
every app with a launcher entry. A choice is saved only if Android can launch
it. [Fotoo](https://play.google.com/store/apps/details?id=com.bo.fotoo) is the
default.

Nobody can answer Android's permission prompts on the frame, so the
controller grants the chosen app these permissions if it requests them:
location (approximate and precise, for weather) and photos and videos
(`READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, `READ_EXTERNAL_STORAGE`,
`ACCESS_MEDIA_LOCATION`, for pictures stored on the frame). It grants them
at boot, after a controller update, when the app is installed or updated
(while the key service runs) and when you choose the app. Phone, accounts,
audio and notifications are left to Android. A permission revoked in
Android's settings comes back at the next of those events. The list is
`PhotoAppGrants`; the platform signature gives the controller
`GRANT_RUNTIME_PERMISSIONS`. An image's default-permissions file can't do
this, because Android applies those only to apps in the system image.

## Keys and lights

An Accessibility service, **Frame buttons and gestures**, reads the touch
keys and the hand-gesture sensor:

- **Star** wakes the screen and opens the photo app. **Holding** it for a
  second turns the screen off. Waking from off needs the image's key layout
  (see [how it works](how-it-works.md)).
- **Hand swipes** send Left/Right arrow keys, corrected for the frame's
  rotation, but only while the photo app is in front. Fotoo responds to
  arrow keys; other apps may not. **Up** makes the screen one step brighter
  and **down** one step dimmer (see [Brightness](#brightness)).
- **+/−** pass through as volume keys.

The sensor often reports a hand's return motion as a swipe the opposite way,
up to about 1.1 s later. The controller ignores a swipe opposite to the last
accepted one within 1.2 s (`GestureFilter`); a repeated swipe the same way is
never dropped. To reverse on purpose, wait a moment. Pulling the hand toward
you after a swipe, instead of back across the sensor, avoids the echo.

A small arrow in the bottom-right corner of the screen briefly shows each
swipe the controller recognised, in the direction it was read (`GestureHint`).
It always shows in control mode; elsewhere it shows for every recognised
swipe, even one that does nothing on that screen, unless **Show swipe direction** is
turned off. Dropped return motions show nothing.

### Control mode

**Press Star twice** (within 0.5 s) to operate any screen without a mouse,
for example Fotoo's settings. While it lasts, a thin light-blue border
outlines the screen and the key lights stay on.

- Swipes are arrow keys in all four directions, corrected for rotation.
- **+** selects (D-pad center); **−** is Back.
- **Star** leaves and reopens the photo app at its slideshow, whatever
  screen it was on. Control mode also ends after 2 minutes without a key or
  swipe (also reopening the photo app) or when the screen turns off.

Dialogs such as Android's permission prompt open with nothing selected, and
arrow keys can't reach their buttons. In control mode (and for LAN `key`),
the first arrow on such a screen selects its first button instead of moving
(`FocusRepair`).

Arrows and select are injected as D-pad keys (`SOURCE_DPAD`), as a TV remote
sends them. Arrows from a keyboard source stay inside a focused text field to
move its cursor, so control mode could not leave the frame name field; D-pad
arrows move the cursor to one end and then move focus on.

The controller injects a swipe's arrow only after its key handler has
returned, as it does for LAN keys. In 0.6.3 it injected from inside the
handler, and on frame 002 control-mode swipes then went no further than the
first control or two of Frame settings; LAN keys on the same screen worked.

Each can be turned off in Frame settings, under **Buttons and gestures**. The
controller re-enables the service at every boot unless Key Mapper's service
is on. Turning the service off in Android's Accessibility settings therefore
lasts only until the next boot; use Frame settings instead.

**Light up buttons when used** keeps the key backlight on for a few
seconds after a press or swipe (0–60 s over the LAN), through the
`frame-led` helper in the image.

### Wake by reaching

With **Wake when a hand is near** on (the default), hold a hand about
5–15 cm in front of the sensor for a second or two and the frame wakes. It
starts watching 10 s after the screen turns off, or after the controller
starts while the screen is off, and stops when the screen turns on. The
sensor can't detect swipes and proximity at once, so swipes do nothing while
the screen is off; Star still wakes it.

In proximity mode the sensor raises no interrupt, so nothing can wake a
suspended processor. From screen-off until the screen turns on again, the
controller holds a partial wake lock (a timer alone would not count the
10 s while the processor is suspended) and `frame-led` reads the sensor once
a second; two near readings in a row wake the screen, so a hand passing by
doesn't. The processor stays idle rather than suspended while the screen is
off. Lenovo's stock software switched the sensor to proximity when the frame
slept in the same way. Turn the setting off to let the processor suspend
overnight.

## Brightness

**Automatic brightness** (Frame settings, on the LAN `auto_brightness`)
uses the front light sensor with Lenovo's stock lux-to-brightness curve,
from the image's `FrameFramework` overlay. A swipe up or down then adjusts
the curve the way Android's brightness slider does: the adjustment holds
until the room light changes a lot or the screen has been off for a while.
With it off, the screen holds a fixed level, and swipes and the LAN
`brightness` command change that level. Swipes step through 9, 20, 35, 55,
80, 110, 145, 185 and 235.

## Name

The frame's name, shown to Bluetooth devices and as Android's device name,
is **Lenovo Smart Frame** until changed in Frame settings or with the LAN
`set_name` (up to 40 characters). Both names change together. The **Name**
button opens a text box, which needs a keyboard or mouse; gestures can't
type, so use the LAN to rename a frame without one.

## Schedule

The **Schedule** row in Frame settings shows the current schedule (for
example "Sleep 22:00, wake 07:00 every day") and opens its own page. There,
**Sleep on a schedule** turns the screen off at **Sleep** and on at **Wake**,
waking on the days under **Wake on**, in the chosen time zone. A sleep time
earlier than wake means the next day. Nothing changes until **Save**; Back
leaves without saving. The page shows the next change, for example "Next:
sleep today at 22:00".

Sleep and Wake open an hour : minute picker in 5-minute steps. Up makes the
time later and down earlier, left and right switch between hours and minutes,
**+** keeps the time and **−** cancels; Save and Cancel buttons are there for a
mouse. Time zone opens a list with the current zone selected. The schedule
page keeps the main screen short, since gestures move one row at a time. Wake also opens the photo app. Exact alarms
drive it, so it works while the screen is off. Turn off the photo app's own
schedule so the two don't fight.

After a restart, the screen follows the schedule: on during wake hours, off
during sleep hours, and always on without a schedule. Android's SystemUI would
otherwise turn the screen back off at start when it was off at shutdown (the
`restart_nap_after_start` setting), so a frame restarted while asleep stayed
dark until its next scheduled wake. The controller clears that setting at boot
and turns the screen back on a few seconds after SystemUI's nap.

Waking the frame during sleep hours (Star, reaching or the LAN `wake`) is temporary: it
turns off again 30 minutes after the last key, swipe or wake, unless the
scheduled wake comes first. The LAN `stay_awake` command suspends this until
the frame next turns off or restarts.

## LAN remote

An optional encrypted remote on TCP port 8765. It's for scripts and home
automation on your own network. It is off by default.

- The frame answers only on private IPv4 Wi-Fi (`10.*`, `172.16–31.*`,
  `192.168.*`), and only to clients on the same subnet. It ignores VPNs.
- Pairing uses a six-character code shown on the frame, valid for two
  minutes and five attempts. The code is never sent; J-PAKE (Bouncy Castle)
  proves both sides know it. The frame then issues the client a random
  credential. Every request and response is encrypted with AES-GCM under
  keys derived for that connection.
- **Remove paired devices** revokes all credentials.

To pair:

1. Frame settings › **Remote control on home Wi-Fi**, then **Pair a phone
   or computer**. The frame shows its address and a code.
2. On the computer, with `frame-lan-client.jar` from `controller/build.sh`
   and Java 8 or newer, type the code when asked:

   ```bash
   java -jar frame-lan-client.jar pair FRAME_IP ~/.frame.key
   ```

   Keep `~/.frame.key` private (mode 600); it's the frame's credential.

Then send JSON commands:

```bash
java -jar frame-lan-client.jar send FRAME_IP ~/.frame.key '{"action":"status"}'
```

| Action | Fields | Effect |
|---|---|---|
| `status` | | Screen state, photo app and whether it's in front, time zone, volume, `name`, `brightness` (the fixed level), `brightness_on_screen`, `auto_brightness`, last sleep reason, `stay_awake`, `night_sleep_at` (UTC, or null) |
| `open` | | Open the photo app |
| `wake` / `sleep` | | Screen on (and open the photo app) / screen off |
| `stay_awake` | `value` true/false | Keep a night-time wake on until the frame next turns off |
| `next` / `previous` | | Arrow key to the photo app |
| `key` | `key` `up`/`down`/`left`/`right`/`select`/`back` | The key to whatever is in front, as in control mode (screen must be on). For a future phone remote relayed by Switchboard |
| `volume` | `value` 0–max | Media volume |
| `brightness` | `value` 1–255 | Screen brightness (with automatic brightness on, an adjustment to the curve) |
| `auto_brightness` | `value` true/false | Automatic brightness on or off |
| `set_name` | `name` | Frame name, 1–40 characters |
| `orientation` | `value` -1–3 | -1 auto-rotate, 0–3 fixed rotation |
| `screen_timeout` | `seconds` 30–86400 | Screen-off timeout |
| `set_system_zone` | `zone`, e.g. `"Europe/Madrid"` | Time zone |
| `inputs` / `set_input` | `name` (`star`, `volume`, `portrait`, `landscape`, `swipe_arrows`, `reach_wake`), `enabled` | Read or switch key handling |
| `lights` | `seconds` 0–60 | Key backlight time; lights them now |
| `photo_apps` / `set_photo_app` | `package` | List or choose the photo app |
| `schedule` / `set_schedule` | `enabled`, `wake`, `sleep` (`HH:mm`), `zone`, `days` (bit mask, Monday = 1 … Sunday = 64) | Read or set the schedule |

## Updating the controller

Rebuild with `controller/build.sh` and install over the built-in copy:

```bash
adb install -r controller/out/frame-controller-system.apk
```

The version code must be higher than the installed one. If the install hangs,
Play Protect is waiting for an answer to "send app for scanning?". On the
LiteGapps Play Store this dialog sometimes fails to open (`PlayProtectDialogsActivity
started without readable params` in logcat), so nothing appears on screen. Stop
the install and use this instead:

```bash
adb push controller/out/frame-controller-system.apk /data/local/tmp/fc.apk
adb shell settings put global verifier_verify_adb_installs 0
adb shell pm install -r /data/local/tmp/fc.apk
adb shell settings delete global verifier_verify_adb_installs
adb shell rm /data/local/tmp/fc.apk
```

Don't take screenshots during an install over USB: on frame 002 the USB link
dropped during one, and the frame had to be unplugged and replugged.

**Never run
`pm uninstall-system-updates app.ruiz.framecontroller`**: it erases the
controller's settings (LAN pairing, schedule) and Android turns off its key
service.
