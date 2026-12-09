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

An Accessibility service, **Frame Controller hardware keys**, reads the touch
keys and the hand-gesture sensor:

- **Star** wakes the screen and opens the photo app. **Holding** it for a
  second turns the screen off. Waking from off needs the image's key layout
  (see [how it works](how-it-works.md)).
- **Hand swipes** send Left/Right arrow keys, corrected for the frame's
  rotation, but only while the photo app is in front. Fotoo responds to
  arrow keys; other apps may not. Up/down swipes do nothing here.
- **+/−** pass through as volume keys.

The sensor often reports a hand's return motion as a swipe the opposite way,
up to about 1.1 s later. The controller ignores a swipe opposite to the last
accepted one within 1.2 s (`GestureFilter`); a repeated swipe the same way is
never dropped. To reverse on purpose, wait a moment. Pulling the hand toward
you after a swipe, instead of back across the sensor, avoids the echo.

A small arrow in the bottom-right corner of the screen briefly shows each
swipe the controller recognised, in the direction it was read (`GestureHint`).
It always shows in control mode; elsewhere it shows for every recognised
swipe, even one that does nothing on that screen, unless **Show swipe arrows
outside control mode** is turned off. Dropped return motions show nothing.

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

The controller injects a swipe's arrow only after its key handler has
returned, as it does for LAN keys. In 0.6.3 it injected from inside the
handler, and on frame 002 control-mode swipes then went no further than the
first control or two of Frame settings; LAN keys on the same screen worked.

Each can be turned off in Frame settings. The controller re-enables the
service at every boot unless Key Mapper's service is on. Turning the service
off in Android's Accessibility settings therefore lasts only until the next
boot; use Frame settings instead.

**Light buttons after a press or swipe** sets how long the key backlight
stays on (0–60 s), through the `frame-led` helper in the image.

## Schedule

**Frame settings › Schedule** turns the screen off at **Sleep** and on at
**Wake**, on the selected days, in the given time zone. A sleep time earlier
than wake means the next day. Wake also opens the photo app. Exact alarms
drive it, so it works while the screen is off. Turn off the photo app's own
schedule so the two don't fight.

After a restart, the screen follows the schedule: on during wake hours, off
during sleep hours, and always on without a schedule. Android's SystemUI would
otherwise turn the screen back off at start when it was off at shutdown (the
`restart_nap_after_start` setting), so a frame restarted while asleep stayed
dark until its next scheduled wake. The controller clears that setting at boot
and turns the screen back on a few seconds after SystemUI's nap.

Waking the frame during sleep hours (Star or the LAN `wake`) is temporary: it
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
- **Forget paired LAN clients** revokes all credentials.

To pair:

1. Frame settings › **Enable LAN control on private Wi-Fi**, then **Pair a
   LAN client**. The frame shows its address and a code.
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
| `status` | | Screen state, photo app and whether it's in front, time zone, volume, brightness, last sleep reason, `stay_awake`, `night_sleep_at` (UTC, or null) |
| `open` | | Open the photo app |
| `wake` / `sleep` | | Screen on (and open the photo app) / screen off |
| `stay_awake` | `value` true/false | Keep a night-time wake on until the frame next turns off |
| `next` / `previous` | | Arrow key to the photo app |
| `key` | `key` `up`/`down`/`left`/`right`/`select`/`back` | The key to whatever is in front, as in control mode (screen must be on). For a future phone remote relayed by Switchboard |
| `volume` | `value` 0–max | Media volume |
| `brightness` | `value` 1–255 | Screen brightness |
| `orientation` | `value` -1–3 | -1 auto-rotate, 0–3 fixed rotation |
| `screen_timeout` | `seconds` 30–86400 | Screen-off timeout |
| `set_system_zone` | `zone`, e.g. `"Europe/Madrid"` | Time zone |
| `inputs` / `set_input` | `name` (`star`, `volume`, `portrait`, `landscape`), `enabled` | Read or switch key handling |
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
