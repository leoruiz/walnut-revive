#!/usr/bin/env python3
"""Build the Frame OS system image for the Lenovo Smart Frame CD-3L501F (Walnut).

Starts from the pinned LineageOS 20 GSI and applies every Walnut change in one
pass: package and overlay trims, init and startup fixes, Google Play
(LiteGapps), Frame Controller, the LED helper and its SELinux policy. The result
is repacked with shared blocks and signed with your own AVB key.

See docs/how-it-works.md for the reason behind each change.
"""

import argparse
import hashlib
import os
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
import time
from pathlib import Path, PurePosixPath

HERE = Path(__file__).resolve().parent
WALNUT = HERE / "walnut"

GSI_SHA256 = "ed05812760984af2a36514ceb487fde58705de636a2f849a6722e59d5016baf4"
LITEGAPPS_SHA256 = "dfa6199e4c0d68fcc22362c234575bb158b92e0f57e0eddafbaa9378375b3a62"
# MindTheGapps 13.0.0-arm64-20231025_200931: same Play Store release and signer as
# LiteGapps' copy, but with 64-bit native code. LiteGapps ships only 32-bit code.
PLAY_STORE_SHA256 = "a2eba7f37baf3d50fd373c8436cd99acd7589835c9d2b0c9ec4c3dca830d337b"
BLUETOOTH_JNI_SHA256 = "3aa668cc6af0b5da2f9ef977ff5dc53f61918cfa7155def0b85d96a2efdcfd3e"
STOCK_BLUETOOTH_JNI_SHA256 = "5a4eecd74d8aae691fa127cce46da2b0aec4e1f56ad2e0657bebee06d48f6e66"
# AOSP test platform certificate; the GSI's system apps are signed with it.
PLATFORM_CERT_SHA256 = "c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8"
CONTROLLER_PACKAGE = "app.ruiz.framecontroller"
EXT4_BYTES = 2369781760
INCREMENTAL = "ro.build.version.incremental=eng.crossg.20251022.000945"

SYSTEM_FILE = "u:object_r:system_file:s0"
PHHSU_EXEC = "u:object_r:phhsu_exec:s0"


def fail(message):
    raise SystemExit(f"build-system: {message}")


def require(condition, message):
    if not condition:
        fail(message)


def sha256(path):
    digest = hashlib.sha256()
    with open(path, "rb") as stream:
        for chunk in iter(lambda: stream.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def run(*args, **kwargs):
    return subprocess.run([str(a) for a in args], check=True, **kwargs)


def output(*args):
    return run(*args, capture_output=True, text=True).stdout


class Image:
    """A writable ext4 image edited through debugfs."""

    def __init__(self, path, work):
        self.path = path
        self.work = work
        self.ops = []
        self.labels = {}
        self.expected = {}

    def stat(self, path):
        result = subprocess.run(["debugfs", "-R", f"stat {path}", str(self.path)],
                                capture_output=True, text=True)
        return result.stdout if "Inode:" in result.stdout else None

    def kind(self, path):
        stat = self.stat(path)
        if stat is None:
            return None
        return re.search(r"Type: (\w+)", stat).group(1)

    def metadata(self, path):
        stat = self.stat(path)
        require(stat is not None, f"missing {path}")
        mode = int(re.search(r"Mode:\s+([0-7]+)", stat).group(1), 8)
        uid, gid = re.search(r"User:\s+(\d+)\s+Group:\s+(\d+)", stat).groups()
        mtime = re.search(r"^ mtime: (0x[0-9a-f]+)", stat, re.MULTILINE).group(1)
        label = re.search(r'security\.selinux \(\d+\) = "([^"\\]+)', stat).group(1)
        return mode, uid, gid, mtime, label

    def children(self, path):
        listing = output("debugfs", "-R", f"ls -p {path}", self.path)
        names = []
        for line in listing.splitlines():
            fields = line.split("/")
            if len(fields) >= 7 and fields[5] not in ("", ".", ".."):
                names.append(fields[5])
        return names

    def dump(self, path, dest):
        run("debugfs", "-R", f"dump {path} {dest}", self.path, capture_output=True)
        require(dest.exists(), f"could not read {path}")
        return dest

    def label_file(self, label):
        if label not in self.labels:
            path = self.work / f"label.{len(self.labels)}"
            path.write_bytes(label.encode() + b"\0")
            self.labels[label] = path
        return self.labels[label]

    def set_meta(self, path, mode, uid, gid, label, mtime):
        self.ops += [f"sif {path} mode 0{mode:o}", f"sif {path} uid {uid}", f"sif {path} gid {gid}"]
        self.ops += [f"sif {path} {field} {mtime}" for field in ("atime", "ctime", "mtime")]
        self.ops.append(f"ea_set -f {self.label_file(label)} {path} security.selinux")
        self.expected[path] = (mode & 0o7777, str(uid), str(gid), label)

    def remove(self, path):
        kind = self.kind(path)
        require(kind is not None, f"expected {path} to exist")
        if kind == "directory":
            for name in self.children(path):
                self.remove(f"{path}/{name}")
            self.ops.append(f"rmdir {path}")
        else:
            self.ops.append(f"rm {path}")

    def mkdir(self, path, mtime):
        self.ops.append(f"mkdir {path}")
        self.set_meta(path, 0o40755, 0, 0, SYSTEM_FILE, mtime)

    def add(self, source, path, mode, uid, gid, label, mtime):
        require(self.kind(path) is None, f"refusing to overwrite {path}")
        self.ops.append(f"write {source} {path}")
        self.set_meta(path, 0o100000 | mode, uid, gid, label, mtime)

    def replace(self, source, path, mtime=None):
        """Replace contents, keeping mode, owner, label and (by default) mtime."""
        mode, uid, gid, old_mtime, label = self.metadata(path)
        self.ops += [f"rm {path}", f"write {source} {path}"]
        self.set_meta(path, 0o100000 | mode, uid, gid, label, mtime or old_mtime)

    def commit(self):
        script = self.work / "ops"
        script.write_text("".join(f"{op}\n" for op in self.ops))
        log = output("debugfs", "-w", "-f", script, self.path)
        errors = [line for line in log.splitlines()
                  if re.search(r"(?i)error|not found|cannot|could not|already exists", line)]
        require(not errors, "debugfs reported:\n" + "\n".join(errors[:20]))
        for path, want in self.expected.items():
            mode, uid, gid, _, label = self.metadata(path)
            require((mode & 0o7777, uid, gid, label) == want, f"{path} has wrong metadata after writing")
        self.ops, self.expected = [], {}


def drop_blocks(text, starts, keep_skipping_blank=False):
    """Remove init blocks whose first line matches one of `starts`.

    A block is its header plus following indented lines, ending at a blank line
    (removed too) or the next unindented line.
    """
    kept, removed, skip = [], [], False
    for line in text.splitlines(keepends=True):
        bare = line.rstrip("\n")
        if any(re.match(start, bare) for start in starts):
            skip = True
            removed.append(bare)
            continue
        if skip and bare == "":
            removed.append(bare)
            if not keep_skipping_blank:
                skip = False
            continue
        if skip and bare[:1] in (" ", "\t"):
            removed.append(bare)
            continue
        skip = False
        kept.append(line)
    return "".join(kept), removed


def remove_once(text, pattern):
    result, count = re.subn(pattern, "", text, flags=re.MULTILINE | re.DOTALL)
    require(count == 1, f"expected exactly one match for {pattern!r}")
    return result


def edit_init_rc(text):
    # BoringSSL self-tests block early init on every boot; the Conscrypt APEX
    # checks repeat them after apexd. Integrity of the libraries is still
    # covered by dm-verity.
    text = remove_once(text, r"^# Run boringssl self test[^\n]*\n"
                             r"on init && property:ro\.product\.cpu\.abilist32=\*\n"
                             r"    exec_start boringssl_self_test32\n"
                             r"on init && property:ro\.product\.cpu\.abilist64=\*\n"
                             r"    exec_start boringssl_self_test64\n")
    for abi in (32, 64):
        text = remove_once(text, rf"^on property:apexd\.status=ready && property:ro\.product\.cpu\.abilist{abi}=\*\n"
                                 rf"    exec_start boringssl_self_test_apex{abi}\n")
        text = remove_once(text, rf"^service boringssl_self_test{abi} /system/bin/boringssl_self_test{abi}\n"
                                 r"    reboot_on_failure reboot,boringssl-self-check-failed\n"
                                 r"    stdio_to_kmsg\n\n")
        text = remove_once(text, rf"^service boringssl_self_test_apex{abi} /apex/com\.android\.conscrypt/bin/boringssl_self_test{abi}\n"
                                 r"    reboot_on_failure reboot,boringssl-self-check-failed\n"
                                 r"    stdio_to_kmsg\n\n")
    require(not re.search(r"^(?:service |\s*exec_start )boringssl_self_test", text, re.MULTILINE),
            "BoringSSL self-test still referenced in init.rc")
    return text


def edit_vndk_rc(text):
    text, removed = drop_blocks(text, [
        r"on property:ro\.sf\.lcd_density=\*$",        # restarts surfaceflinger every boot
        r"# Set watchdog timer to 30 seconds",          # races the vendor watchdogd
        r"service watchdogd-gsi ",
        r"on property:persist\.bluetooth\.system_audio_hal\.enabled=\*$",  # restarts audio
        r"on property:persist\.sys\.phh\.xiaomi\.dt2w=\*$",              # no xiaomi touch
    ])
    require(len(removed) == 14, f"vndk.rc: expected 14 removed lines, got {len(removed)}")
    require(not re.search(r"lcd_density|watchdogd|system_audio_hal|xiaomi\.dt2w", text),
            "vndk.rc still has a trimmed trigger")
    return text


def edit_zygote_rc(text):
    # Walnut runs a 64-bit-only framework; the 32-bit zygote only served WebView.
    text, removed = drop_blocks(text, [r"service zygote_secondary "], keep_skipping_blank=True)
    require(len([line for line in removed if line]) == 9, "zygote_secondary block changed upstream")
    require("zygote_secondary" not in text and "app_process32" not in text, "32-bit zygote remains")
    require(re.search(r"^service zygote /system/bin/app_process64 ", text, re.MULTILINE), "no 64-bit zygote")
    return text


def edit_build_prop(text):
    lines = text.splitlines(keepends=True)
    require(lines.count(INCREMENTAL + "\n") == 1, "unexpected build incremental")
    require(not any(line.startswith("debug.sf.nobootanimation=") for line in lines),
            "boot animation already configured")
    # A new incremental makes PackageManager treat the first boot as an upgrade
    # and re-derive app ABIs for the 64-bit-only framework.
    lines = [INCREMENTAL + ".walnut64\n" if line == INCREMENTAL + "\n" else line for line in lines]
    # The boot animation pinned ~1.3 GB of the frame's 2 GB of RAM.
    lines.insert(len(lines) - 1, "debug.sf.nobootanimation=1\n")
    return "".join(lines)


def edit_text(image, work, path, transform):
    local = image.dump(path, work / (Path(path).name + ".orig"))
    edited = work / Path(path).name
    edited.write_text(transform(local.read_text(encoding="ascii")), encoding="ascii")
    image.replace(edited, path)
    return edited


def extract_litegapps(zip_path, work):
    """Extract LiteGapps' arm64/API 33 system payload; returns (files, dirs)."""
    payload = work / "litegapps"
    archive_path = work / "litegapps.tar.xz"
    with open(archive_path, "wb") as out:
        run("unzip", "-p", zip_path, "files/files.tar.xz", stdout=out)
    prefix = ("arm64", "33", "system")
    files = []
    with tarfile.open(archive_path, "r:xz") as archive:
        for member in archive:
            parts = PurePosixPath(member.name).parts
            if member.isdir() and parts == prefix[:len(parts)]:
                continue
            safe = all(x not in (".", "..") and re.fullmatch(r"[A-Za-z0-9._-]+", x) for x in parts)
            require(safe and parts[:3] == prefix and len(parts) >= 4 and parts[3] in ("product", "system_ext"),
                    f"unexpected LiteGapps path {member.name!r}")
            target = payload / Path(*parts[2:])
            if member.isdir():
                target.mkdir(parents=True, exist_ok=True)
                continue
            require(member.isfile() and target.suffix in (".apk", ".xml", ".jar", ".der"),
                    f"unexpected LiteGapps entry {member.name!r}")
            target.parent.mkdir(parents=True, exist_ok=True)
            with archive.extractfile(member) as source, target.open("xb") as out:
                shutil.copyfileobj(source, out)
            files.append("/" + target.relative_to(payload).as_posix())
    # Let Play services use Bluetooth without a runtime prompt the frame cannot answer.
    extra = "/system/product/etc/default-permissions/frame-gms-bluetooth.xml"
    (payload / extra.lstrip("/")).write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n'
        "<exceptions>\n"
        '    <exception package="com.google.android.gms">\n'
        '        <permission name="android.permission.BLUETOOTH_CONNECT" fixed="false"/>\n'
        '        <permission name="android.permission.BLUETOOTH_SCAN" fixed="false"/>\n'
        "    </exception>\n"
        "</exceptions>\n")
    files.append(extra)
    dirs = sorted({str(d) for f in files for d in PurePosixPath(f).parents if len(d.parts) > 3})
    return payload, sorted(files), dirs


def apk_check(tools, apk, package, platform):
    run(tools / "apksigner", "verify", "--min-sdk-version", "33", apk, capture_output=True)
    badging = output(tools / "aapt2", "dump", "badging", apk)
    require(f"package: name='{package}' " in badging, f"{apk} is not {package}")
    # The image has no 32-bit zygote; Android rejects apps whose only native code is 32-bit.
    native = re.search(r"^native-code: (.*)$", badging, re.MULTILINE)
    require(not native or "'arm64-v8a'" in native.group(1), f"{apk} has no 64-bit native code")
    if platform:
        certs = output(tools / "apksigner", "verify", "--print-certs", apk)
        require(f"Signer #1 certificate SHA-256 digest: {PLATFORM_CERT_SHA256}" in certs.splitlines(),
                f"{apk} is not signed with the platform key")


def build_overlay(args, work, directory, package):
    """A platform-signed static resource overlay from image/<directory>."""
    tools = args.build_tools
    overlay = HERE / directory
    compiled = work / f"{directory}.zip"
    unsigned = work / f"{directory}-unsigned.apk"
    run(tools / "aapt2", "compile", "--dir", overlay / "res", "-o", compiled)
    run(tools / "aapt2", "link", "--manifest", overlay / "AndroidManifest.xml", "-I", args.android_jar,
        "--no-resource-deduping", "--no-resource-removal", "-o", unsigned, compiled)
    apk = work / f"{directory}.apk"
    run(tools / "apksigner", "sign", "--v4-signing-enabled", "false", "--key", args.platform_key,
        "--cert", args.platform_cert, "--out", apk, unsigned)
    apk_check(tools, apk, package, platform=True)
    return apk


def build_frame_led(work):
    binary = work / "frame-led"
    run("aarch64-linux-gnu-gcc", "-static", "-O2", "-Wall", "-Wextra", "-Werror",
        WALNUT / "frame-led.c", "-o", binary)
    return binary


def patch_sepolicy(image, work, vendor):
    """Add the frame-led domain to the platform policy and check it compiles
    against this frame's vendor policy."""
    base = "/system/etc/selinux"
    cil = {name: image.dump(f"{base}/{rel}", work / name) for name, rel in (
        ("plat_sepolicy.cil", "plat_sepolicy.cil"),
        ("29.0.cil", "mapping/29.0.cil"),
        ("29.0.compat.cil", "mapping/29.0.compat.cil"),
        ("plat_file_contexts", "plat_file_contexts"))}
    for name, rel in (("ext.cil", "system_ext_sepolicy.cil"), ("ext-compat.cil", "mapping/29.0.compat.cil")):
        cil[name] = image.dump(f"/system/system_ext/etc/selinux/{rel}", work / name)
    for name in ("plat_pub_versioned.cil", "vendor_sepolicy.cil"):
        run("debugfs", "-R", f"dump /etc/selinux/{name} {work / name}", vendor, capture_output=True)
        require((work / name).stat().st_size > 0, f"vendor image has no /etc/selinux/{name}")
    # The vendor policy is Android 10 (29.0); its mapping supplies the LED device type.
    with open(cil["29.0.compat.cil"], "ab") as out:
        out.write((WALNUT / "frame-led.cil").read_bytes())
    run("secilc", "-m", "-M", "true", "-G", "-N", "-c", "30", "-f", "/dev/null", "-o", work / "compiled",
        cil["plat_sepolicy.cil"], cil["29.0.cil"], cil["29.0.compat.cil"], cil["ext.cil"],
        cil["ext-compat.cil"], work / "plat_pub_versioned.cil", work / "vendor_sepolicy.cil")
    # A changed hash makes init ignore a precompiled vendor policy built for
    # another system policy and compile this one instead.
    hash_file = work / "plat_sepolicy_and_mapping.sha256"
    hash_file.write_text(sha256(cil["29.0.compat.cil"]) + "\n")
    with open(cil["plat_file_contexts"], "a") as out:
        out.write("\n/dev/socket/frame-led -s u:object_r:frame_led_socket:s0\n"
                  "/system/bin/frame-led -- u:object_r:frame_led_exec:s0\n")
    image.replace(cil["29.0.compat.cil"], f"{base}/mapping/29.0.compat.cil")
    image.replace(hash_file, f"{base}/plat_sepolicy_and_mapping.sha256")
    image.replace(cil["plat_file_contexts"], f"{base}/plat_file_contexts")


def read_list(path):
    return [line.strip() for line in path.read_text().splitlines()
            if line.strip() and not line.startswith("#")]


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("gsi", type=Path, help="lineage-20.0-20251021-UNOFFICIAL-arm64_bvN.img (unpacked)")
    parser.add_argument("litegapps", type=Path, help="LiteGapps-arm64-13.0-20261204-official.zip")
    parser.add_argument("play_store", type=Path, help="Phonesky.apk from MindTheGapps-13.0.0-arm64-20231025_200931.zip")
    parser.add_argument("controller", type=Path, help="platform-signed Frame Controller APK (controller/build.sh)")
    parser.add_argument("vendor", type=Path, help="raw image of this frame's vendor partition")
    parser.add_argument("avb_key", type=Path, help="your AVB RSA-2048 private key (PEM, mode 600)")
    parser.add_argument("output", type=Path)
    parser.add_argument("--bluetooth-jni", type=Path,
                        help="optional patched libbluetooth_jni.so from bluetooth/ (fixes scan crashes)")
    args = parser.parse_args()

    env = {name: os.environ.get(name) for name in (
        "ANDROID_JAR", "ANDROID_BUILD_TOOLS", "FRAME_PLATFORM_CERT", "FRAME_PLATFORM_KEY", "AVBTOOL")}
    missing = [name for name, value in env.items() if not value]
    require(not missing, "set " + ", ".join(missing) + " (see docs/install.md)")
    args.android_jar = Path(env["ANDROID_JAR"])
    args.build_tools = Path(env["ANDROID_BUILD_TOOLS"])
    args.platform_cert = Path(env["FRAME_PLATFORM_CERT"])
    args.platform_key = Path(env["FRAME_PLATFORM_KEY"])
    avbtool = Path(env["AVBTOOL"])
    args.output = args.output.resolve()
    require(not args.output.exists(), f"{args.output} already exists")
    require(sha256(args.gsi) == GSI_SHA256, "the GSI is not the pinned LineageOS 20 build")
    require(sha256(args.litegapps) == LITEGAPPS_SHA256, "LiteGapps is not the pinned release")
    require(sha256(args.play_store) == PLAY_STORE_SHA256, "the Play Store APK is not the pinned MindTheGapps copy")
    if args.bluetooth_jni:
        require(sha256(args.bluetooth_jni) == BLUETOOTH_JNI_SHA256, "unexpected Bluetooth JNI build")
    apk_check(args.build_tools, args.controller, CONTROLLER_PACKAGE, platform=True)

    stamp = f"0x{int(time.time()):08x}"
    with tempfile.TemporaryDirectory(dir=args.output.parent, prefix=".frame-os.") as tmp:
        work = Path(tmp)
        edit = work / "edit.img"
        print("Copying and expanding the GSI image")
        shutil.copyfile(args.gsi, edit)
        with open(edit, "r+b") as stream:
            stream.truncate(EXT4_BYTES + 768 * 1024 * 1024)
        run("resize2fs", edit, capture_output=True)
        result = subprocess.run(["e2fsck", "-fy", "-E", "unshare_blocks", str(edit)], capture_output=True, text=True)
        require(result.returncode <= 1, "e2fsck failed:\n" + result.stdout[-2000:])
        image = Image(edit, work)

        print("Adding Google Play, Frame Controller and Walnut files")
        payload, files, dirs = extract_litegapps(args.litegapps, work)
        shutil.copyfile(args.play_store, payload / "system/product/priv-app/Phonesky/Phonesky.apk")
        apks = [f for f in files if f.endswith(".apk")]
        for package, path in (("com.android.vending", "/system/product/priv-app/Phonesky/Phonesky.apk"),
                              ("com.google.android.gms", "/system/product/priv-app/GmsCore/GmsCore.apk"),
                              ("com.google.android.gsf",
                               "/system/system_ext/priv-app/GoogleServicesFramework/GoogleServicesFramework.apk")):
            require(path in apks, f"LiteGapps lacks {path}")
            apk_check(args.build_tools, payload / path.lstrip("/"), package, platform=False)
        for path in dirs:
            kind = image.kind(path)
            require(kind in (None, "directory"), f"{path} is not a directory")
            if kind is None:
                image.mkdir(path, stamp)
        for path in files:
            image.add(payload / path.lstrip("/"), path, 0o644, 0, 0, SYSTEM_FILE, stamp)

        controller_dir = "/system/product/app/FrameController"
        image.mkdir(controller_dir, stamp)
        image.add(args.controller, f"{controller_dir}/FrameController.apk", 0o644, 0, 0, SYSTEM_FILE, stamp)
        # FrameDefaults: auto-rotate on for a fresh install. FrameFramework: automatic
        # brightness with Lenovo's curve.
        for directory, package, name in (("overlay", "app.ruiz.frame.defaults", "FrameDefaults"),
                                         ("framework-overlay", "app.ruiz.frame.framework", "FrameFramework")):
            image.add(build_overlay(args, work, directory, package), f"/system/product/overlay/{name}.apk",
                      0o644, 0, 0, SYSTEM_FILE, stamp)
        image.add(build_frame_led(work), "/system/bin/frame-led", 0o755, 0, 0,
                  "u:object_r:frame_led_exec:s0", stamp)
        for name, path, mode, gid, label in (
                ("frame-led.rc", "/system/etc/init/frame-led.rc", 0o644, 0, SYSTEM_FILE),
                ("frame-no-telephony.xml", "/system/etc/permissions/frame-no-telephony.xml", 0o644, 0, SYSTEM_FILE),
                ("walnut.rc", "/system/etc/init/walnut.rc", 0o644, 0, SYSTEM_FILE),
                ("as9061d_key.kl", "/system/usr/keylayout/as9061d_key.kl", 0o644, 0, SYSTEM_FILE),
                ("walnut-on-boot.sh", "/system/bin/walnut-on-boot.sh", 0o755, 2000, PHHSU_EXEC)):
            image.add(WALNUT / name, path, mode, 0, gid, label, stamp)
        image.commit()

        print("Replacing startup files")
        run("sh", "-n", WALNUT / "rw-system.sh")
        run("sh", "-n", WALNUT / "walnut-on-boot.sh")
        image.replace(WALNUT / "rw-system.sh", "/system/bin/rw-system.sh")
        edit_text(image, work, "/system/etc/init/hw/init.rc", edit_init_rc)
        edit_text(image, work, "/system/etc/init/vndk.rc", edit_vndk_rc)
        edit_text(image, work, "/system/etc/init/hw/init.zygote64_32.rc", edit_zygote_rc)
        edit_text(image, work, "/system/build.prop", edit_build_prop)
        patch_sepolicy(image, work, args.vendor.resolve())
        jni = "/system/system_ext/apex/com.android.btservices/lib64/libbluetooth_jni.so"
        require(sha256(image.dump(jni, work / "stock-jni.so")) == STOCK_BLUETOOTH_JNI_SHA256,
                "unexpected stock Bluetooth JNI")
        if args.bluetooth_jni:
            image.replace(args.bluetooth_jni, jni)
        image.commit()

        print("Removing unused packages, overlays and services")
        removals = read_list(WALNUT / "remove.list")
        overlays = read_list(WALNUT / "overlay-trim.list")
        keep = read_list(WALNUT / "overlay-keep.list")
        require(not set(overlays) & set(keep), "an overlay is both trimmed and kept")
        require(all(re.fullmatch(r"/system/product/overlay/treble-overlay-[^/]+\.apk", p) for p in overlays),
                "overlay-trim.list may only name phh treble overlays")
        for path in removals + overlays:
            image.remove(path)
        image.commit()
        for path in removals + overlays:
            require(image.kind(path) is None, f"{path} survived removal")
        for path in keep:
            require(image.kind(path) == "regular", f"kept overlay {path} is missing")
        # On "eng." builds PackageManager wipes its cache whenever the cache is
        # older than /system/framework. After a clock reset, Android's boot clock
        # floor is /system's mtime, which the GSI dates 46 minutes before
        # /system/framework, so a cache written then is wiped on the next boot.
        image.ops.append(f"sif /system/framework mtime {image.metadata('/system')[3]}")
        image.commit()
        require(image.metadata("/system/framework")[3] == image.metadata("/system")[3],
                "could not align /system/framework mtime")
        result = subprocess.run(["e2fsck", "-fy", str(edit)], capture_output=True, text=True)
        require(result.returncode <= 1, "e2fsck failed after edits:\n" + result.stdout[-2000:])

        print("Repacking with shared blocks")
        ext4 = work / "ext4.img"
        run("sh", HERE / "repack-image.sh", edit, ext4, EXT4_BYTES)
        edit.unlink()
        print("Signing")
        run(sys.executable, HERE / "sign-system-image.py", avbtool, args.gsi.resolve(), ext4,
            args.output, args.avb_key.resolve())
    print(f"{args.output}\nsha256 {sha256(args.output)}")


if __name__ == "__main__":
    main()
