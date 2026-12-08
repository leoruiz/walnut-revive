"""Check that a rebuilt vendor tree differs from the original only by its
precompiled SELinux policy files."""

import hashlib
import os
import stat
import sys


def inventory(root):
    entries = {}
    for directory, dirs, files in os.walk(root):
        for name in sorted(dirs + files):
            full = os.path.join(directory, name)
            info = os.lstat(full)
            attrs = {k: os.getxattr(full, k, follow_symlinks=False)
                     for k in os.listxattr(full, follow_symlinks=False)}
            payload = None
            if stat.S_ISREG(info.st_mode):
                payload = (info.st_size, digest(full))
            elif stat.S_ISLNK(info.st_mode):
                payload = os.readlink(full)
            entries[os.path.relpath(full, root)] = (info.st_mode, info.st_uid, info.st_gid, attrs, payload)
    return entries


def digest(path):
    with open(path, "rb") as stream:
        return hashlib.sha256(stream.read()).hexdigest()


def main():
    before_root, after_root, policy, plat, system_ext, context = sys.argv[1:]
    before, after = inventory(before_root), inventory(after_root)
    se = "etc/selinux/precompiled_sepolicy"
    expected = {
        se: digest(policy),
        se + ".plat_sepolicy_and_mapping.sha256": digest(plat),
        se + ".system_ext_sepolicy_and_mapping.sha256": digest(system_ext),
    }
    label = {"security.selinux": context.encode() + b"\0"}
    for path, sha in expected.items():
        mode, uid, gid, attrs, payload = after[path]
        assert (stat.S_IMODE(mode), uid, gid, attrs, payload[1]) == (0o644, 0, 0, label, sha), path
    product = se + ".product_sepolicy_and_mapping.sha256"
    assert product not in after, product
    before = {p: v for p, v in before.items() if p not in expected and p != product}
    after = {p: v for p, v in after.items() if p not in expected}
    assert before == after, sorted(set(before) ^ set(after))[:8] or "file contents or metadata changed"
    print(f"Verified {len(after)} unchanged vendor paths and the precompiled policy files")


if __name__ == "__main__":
    main()
