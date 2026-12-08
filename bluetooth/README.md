# Bluetooth scan fix (optional, advanced)

On Walnut, the Bluetooth process crashes when a scan ends. That happens when
you search for devices in Settings or when Play services scans. An HCI capture
showed why: after an inquiry finishes on its own, the vendor side reports a
successful **Inquiry Cancel** completion (`COMMAND_COMPLETE`, opcode
`0x0402`) that Android never sent. Android's HCI layer treats an unexpected
completion as fatal.

`walnut-inquiry-cancel.patch` ignores that one event. It applies only when no
cancel is pending, the event is a valid successful completion, and the
vendor device and model are `Walnut` / `Lenovo CD-3L501F`. The check runs
before the command queue or credits change. All other hardware behaves as
before.

**Without this fix, everything else in Frame OS works**, but scanning for
Bluetooth devices crashes Bluetooth. Use a wired mouse with an OTG adapter,
scrcpy over USB, or [control mode](../docs/controller.md#control-mode).

## What was tested

The patched library was built once and runs on the reference frames, baked
in with `--bluetooth-jni`. With it, the crash stopped. The guard logged the
unsolicited completions, and Bluetooth stayed on. Scans list nearby classic
and Bluetooth LE devices. A Microsoft Wedge Touch Mouse (classic BR/EDR)
paired on Frame OS 0.6.2 and works as a pointer. An explicit cancel by the
user wasn't tested separately.

To pair, put the device in pairing mode while **Pair new device** is open
(it only appears while it's blinking), select it, and confirm **Pair**
within about 30 seconds; the mouse drops the connection if nobody confirms.
Without a mouse, use [control mode](../docs/controller.md#control-mode) to
reach the dialog.

`walnut-inquiry-cancel-test.py` replays the added guard in 11 host
cases, including the captured bytes:

```bash
python3 walnut-inquiry-cancel-test.py path/to/system/gd/hci/hci_layer.cc
```

`image/build-system.py --bluetooth-jni` accepts only that exact build:
`libbluetooth_jni.so`, SHA-256 `3aa668cc6af0b5da2f9ef977ff5dc53f61918cfa7155def0b85d96a2efdcfd3e`.
Android builds aren't byte-reproducible across machines. If you rebuild it,
your library will have a different hash. Test it on your frame with a
temporary bind mount before changing `BLUETOOTH_JNI_SHA256` in the builder.

## Building it

This needs a LineageOS 20 source checkout (about 130 GB with a partial clone) and
a 25-minute module build on a fast Linux machine.

Set `B` to this `bluetooth/` directory and work somewhere with space:

```bash
B=/path/to/walnut-revive/bluetooth
mkdir -p ~/bt-work/platform && cd ~/bt-work/platform
```

1. Check out LineageOS 20 at the revisions that match the GSI's release date,
   pinned by `resolved-manifest.xml`:

   ```bash
   repo init -u https://github.com/LineageOS/android -b lineage-20.0 \
       --partial-clone --clone-filter=blob:none
   cp "$B/resolved-manifest.xml" .repo/manifests/walnut.xml
   repo init -m walnut.xml
   repo sync -c -j8
   ```

   `packages/modules/Bluetooth` must be at
   `59eae8f39d87dce601ef12e7894bd7b9fd18fe09`.

2. Apply the two build-system patches. One adds the LineageOS Soong config
   to the generic ARM64 board; the other limits Soong's memory use:

   ```bash
   git -C build/make apply "$B/walnut-generic-soong.patch"
   git -C build/soong apply "$B/walnut-soong-memory.patch"
   ```

3. Fetch the GSI maintainer's patch set and build:

   ```bash
   cd ~/bt-work
   curl -fsSLo maintainer-patches.tar.gz \
       https://github.com/AndyCGYan/lineage_patches_unified/archive/5715ecd8ef00f97c5892b200761462fe3fae10ca.tar.gz
   cp "$B/resolved-manifest.xml" "$B/walnut-inquiry-cancel.patch" .
   bash "$B/build-walnut-bluetooth.sh" .
   ```

   The script checks the hashes. It applies the seven Bluetooth patches the
   GSI itself carries, then the Walnut patch, and builds the
   `com.android.btservices` APEX.

4. Extract the library:

   ```bash
   unzip -p artifacts/com.android.btservices.apex apex_payload.img > payload.img
   debugfs -R 'dump /lib64/libbluetooth_jni.so libbluetooth_jni.so' payload.img
   ```

These steps were reconstructed from the reference build workspace. Each
input is pinned, but they have not been re-run from an empty machine.
