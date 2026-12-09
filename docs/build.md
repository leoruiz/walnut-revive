# Build the images

You build one file, `frame-os-system.img`. It is the public LineageOS 20 GSI
with the Walnut changes applied, Google Play included and the Frame
Controller built in, signed with your own key. An optional second step builds
a `vendor.img` that skips SELinux compilation at boot (see
[install step 7](install.md#7-optional-precompile-selinux-for-a-7-s-faster-boot)).

Every download is pinned by SHA-256. The builder refuses inputs that don't
match, and it checks the result before writing it.

## Build machine

Use **x86-64 Linux**. Google's Linux build-tools are x86-64 only. The builds
were verified on Ubuntu 22.04 (an OrbStack VM on a Mac works). You need:

- About 12 GB free in the output directory's file system. `/tmp` on tmpfs is
  fine if RAM allows.
- Passwordless `sudo` for `fuse2fs`, `umount` and `mke2fs`. The repacker
  mounts images read-only to share identical blocks.

```bash
sudo apt install e2fsprogs fuse2fs libext2fs-dev gcc gcc-aarch64-linux-gnu \
    libfec-dev libssl-dev secilc openjdk-17-jdk-headless unzip zip python3 curl
```

## Downloads

Keep everything in one working directory. Check each file against the hash
shown.

| What | Where | SHA-256 |
|---|---|---|
| LineageOS 20 GSI `lineage-20.0-20251021-UNOFFICIAL-arm64_bvN.img.gz` | [andyyan-gsi on SourceForge](https://sourceforge.net/projects/andyyan-gsi/files/lineage-20-td/) | after `gunzip`: `ed05812760984af2a36514ceb487fde58705de636a2f849a6722e59d5016baf4` (2,242,465,792 bytes) |
| LiteGapps `LiteGapps-arm64-13.0-20261204-official.zip` | [litegapps on SourceForge](https://sourceforge.net/projects/litegapps/files/litegapps/arm64/33/lite/2026-12-04/) | `dfa6199e4c0d68fcc22362c234575bb158b92e0f57e0eddafbaa9378375b3a62` |
| MindTheGapps `MindTheGapps-13.0.0-arm64-20231025_200931.zip` (only its Play Store) | [MindTheGapps 13.0.0-arm64 releases](https://github.com/MindTheGapps/13.0.0-arm64/releases) | `3ff2edaa75406eb4214402fca6906d4b413ab50afdb1af033d9e396992338d0b`; extracted `Phonesky.apk`: `a2eba7f37baf3d50fd373c8436cd99acd7589835c9d2b0c9ec4c3dca830d337b` |
| Android build-tools 36 (Linux) | `https://dl.google.com/android/repository/build-tools_r36_linux.zip` | `5d9ac77fb6ff43d9da518a337b4fcf8f9097113df531d99ccefe80ef7ce8250b` |
| Android 13 SDK platform (ext5) | `https://dl.google.com/android/repository/platform-33-ext5_r01.zip` | `3d6189a18d0cebd4e518b8728de0e6b940d95c96b57316769dd56ee2d1708d10` |
| Bouncy Castle 1.65 (LAN pairing) | `https://repo1.maven.org/maven2/org/bouncycastle/bcprov-jdk15on/1.65/bcprov-jdk15on-1.65.jar` | `e78f96eb59066c94c94fb2d6b5eb80f52feac6f5f9776898634f8addec6e2137` |
| `avbtool.py` (AOSP android-13.0.0_r83) | see below | `69783733ce5e198317b02a5567cc356e898c891de872f58a963e9d5c082973c6` |
| AOSP platform test key | see below | certificate `c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8` |

```bash
mkdir -p ~/walnut && cd ~/walnut
gunzip -k lineage-20.0-20251021-UNOFFICIAL-arm64_bvN.img.gz
unzip -q build-tools_r36_linux.zip     # creates android-16/ (build-tools 36.0.0)
unzip -j MindTheGapps-13.0.0-arm64-20231025_200931.zip system/product/priv-app/Phonesky/Phonesky.apk
unzip -q platform-33-ext5_r01.zip      # creates android-33-ext5/

aosp=https://android.googlesource.com/platform
curl -fsSL "$aosp/external/avb/+/refs/tags/android-13.0.0_r83/avbtool.py?format=TEXT" | base64 -d > avbtool.py
for f in platform.x509.pem platform.pk8; do
    curl -fsSL "$aosp/build/+/refs/tags/android-13.0.0_r83/target/product/security/$f?format=TEXT" \
        | base64 -d > "$f"
done
openssl x509 -in platform.x509.pem -outform DER | sha256sum   # must print c8a2e9bc…
```

### Why the platform test key

The GSI's own system apps are signed with AOSP's public test platform key.
The Frame Controller and the two overlays (`FrameDefaults`, `FrameFramework`)
must carry the same signature.
That gives the controller its system permissions (screen power, settings,
accessibility) and lets Android accept the overlays. The key is public, so this
adds no secret. It also means the frame's platform signature protects
nothing; see [Before you start](../README.md#before-you-start).

## Your AVB key

The system image carries a verity hash tree signed with a key you create. An
unlocked frame accepts any key. The key exists so the image's integrity data
is consistent and its signature is yours. Make it once and keep it private
(it is also used by the optional vendor step):

```bash
openssl genrsa -out frame-avb.pem 2048 && chmod 600 frame-avb.pem
```

## Build the controller

```bash
export ANDROID_JAR=~/walnut/android-33-ext5/android.jar
export ANDROID_BUILD_TOOLS=~/walnut/android-16
export FRAME_PAIRING_JAR=~/walnut/bcprov-jdk15on-1.65.jar
export FRAME_PLATFORM_CERT=~/walnut/platform.x509.pem
export FRAME_PLATFORM_KEY=~/walnut/platform.pk8
sh controller/build.sh
```

This runs the controller's unit tests, then writes:

- `controller/out/frame-controller-system.apk` (platform signed)
- `controller/out/frame-lan-client.jar` (the [LAN remote](controller.md#lan-remote))

## Build the system image

The builder also needs the frame's own **vendor image**. It compiles the
image's SELinux change against the frame's real vendor policy, because a
policy that doesn't compile stops the frame at boot. A stock frame can't be
read without root, so the install first runs the plain GSI and backs up the
partitions from there ([install step 4](install.md#4-back-up-the-frames-own-partitions)).
Copy that backup here as `vendor-backup.img`, then build.

```bash
export AVBTOOL=~/walnut/avbtool.py      # plus the four exports above
python3 image/build-system.py \
    ~/walnut/lineage-20.0-20251021-UNOFFICIAL-arm64_bvN.img \
    ~/walnut/LiteGapps-arm64-13.0-20261204-official.zip \
    ~/walnut/Phonesky.apk \
    controller/out/frame-controller-system.apk \
    ~/walnut/vendor-backup.img \
    ~/walnut/frame-avb.pem \
    ~/walnut/frame-os-system.img
```

It takes about 10 minutes. The output is 2,407,858,176 bytes: the
2,369,781,760-byte file system plus its hash tree, error correction and AVB
footer. It fits the frame's 2,408,361,984-byte system limit once the unused
`product` partition is deleted. The salt is random, so your image's hash
differs from everyone else's.

Add `--bluetooth-jni libbluetooth_jni.so` to include the Bluetooth fix from
[bluetooth/](../bluetooth/README.md). The builder accepts only the exact
library that was tested on a frame.

## Check the build (optional)

`image/compare-ext4-trees.py` lists every path that differs between two ext4
images: contents, modes, owners, SELinux labels and links. Run it on two
builds of yours to confirm they differ only where you expect.
