#!/usr/bin/env bash
set -euo pipefail

work=${1:?pass the Linux build workspace directory}
work=$(cd "$work" && pwd)
platform="$work/platform"
bluetooth="$platform/packages/modules/Bluetooth"
base=59eae8f39d87dce601ef12e7894bd7b9fd18fe09

test -s "$work/resolved-manifest.xml"
test "$(git -C "$bluetooth" rev-parse HEAD)" = "$base"
cd "$work"
sha256sum -c - <<'SUMS'
b94da7deddfdc1ecec496d648c33f2f20dc53b3e48e12cba8975226a52f911db  maintainer-patches.tar.gz
bf006857b87d1433d27ba75bc371fcb7554b0e4fdbee0575bcabf7ab71a2562c  walnut-inquiry-cancel.patch
SUMS

python3 - "$work" "$bluetooth" <<'PY'
from pathlib import Path
import os
import subprocess
import sys
import tarfile
import tempfile

work, bluetooth = map(Path, sys.argv[1:])
groups = [
    "patches_treble_prerequisite/packages_modules_Bluetooth",
    "patches_treble_td/platform_packages_modules_Bluetooth",
]
patches = []
with tarfile.open(work / "maintainer-patches.tar.gz") as archive:
    for group in groups:
        members = sorted(
            (entry for entry in archive.getmembers()
             if entry.isfile() and str(Path(entry.name).parent).endswith("/" + group)
             and entry.name.endswith(".patch")),
            key=lambda entry: entry.name,
        )
        patches.extend((Path(entry.name).name, archive.extractfile(entry).read()) for entry in members)
assert len(patches) == 7, len(patches)
patches.append(("walnut-inquiry-cancel.patch", (work / "walnut-inquiry-cancel.patch").read_bytes()))
with tempfile.TemporaryDirectory() as tmp:
    env = dict(os.environ, GIT_INDEX_FILE=str(Path(tmp) / "index"))
    subprocess.run(["git", "read-tree", "HEAD"], env=env, cwd=bluetooth, check=True)
    for name, data in patches:
        subprocess.run(["git", "apply", "--cached", "--whitespace=nowarn", "-"],
                       input=data, env=env, cwd=bluetooth, check=True)
    if subprocess.run(["git", "diff", "--quiet"], env=env, cwd=bluetooth).returncode:
        subprocess.run(["git", "diff", "--quiet", "HEAD"], cwd=bluetooth, check=True)
        for name, data in patches:
            print(f"Applying {name}", flush=True)
            subprocess.run(["git", "apply", "--whitespace=nowarn", "-"],
                           input=data, cwd=bluetooth, check=True)
    subprocess.run(["git", "diff", "--quiet"], env=env, cwd=bluetooth, check=True)
PY
git -C "$bluetooth" diff --check -- system/gd/hci/hci_layer.cc

cd "$platform"
apex=out/soong/.intermediates/packages/modules/Bluetooth/apex/com.android.btservices/android_common_scs_com.android.btservices_image/com.android.btservices.apex
(
    set +eu
    source build/envsetup.sh
    lunch aosp_arm64-userdebug || exit
    m --soong-only -j"${BUILD_JOBS:-6}" "$apex"
)
test -s "$apex"
mkdir -p "$work/artifacts"
cp "$apex" "$work/artifacts/com.android.btservices.apex"
sha256sum "$work/artifacts/com.android.btservices.apex"
