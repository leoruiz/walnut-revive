import hashlib
import os
import stat
import sys


def inventory(root):
    entries = {}
    links = {}

    def visit(path):
        full = os.path.join(root, path)
        info = os.lstat(full)
        attrs = {key: os.getxattr(full, key, follow_symlinks=False)
                 for key in os.listxattr(full, follow_symlinks=False)}
        payload = None
        if stat.S_ISREG(info.st_mode):
            digest = hashlib.sha256()
            with open(full, 'rb') as stream:
                for chunk in iter(lambda: stream.read(1024 * 1024), b''):
                    digest.update(chunk)
            payload = (info.st_size, digest.hexdigest())
        elif stat.S_ISLNK(info.st_mode):
            payload = os.readlink(full)
        elif stat.S_ISCHR(info.st_mode) or stat.S_ISBLK(info.st_mode):
            payload = info.st_rdev
        entries[path] = (info.st_mode, info.st_uid, info.st_gid, attrs, payload)
        if stat.S_ISDIR(info.st_mode):
            for name in sorted(os.listdir(full)):
                visit(os.path.join(path, name))
        elif info.st_nlink > 1:
            links.setdefault(info.st_ino, []).append(path)

    visit('')
    return entries, {tuple(sorted(paths)) for paths in links.values()}


before, before_links = inventory(sys.argv[1])
after, after_links = inventory(sys.argv[2])
for prefix in sys.argv[3:]:
    if prefix not in before or not stat.S_ISDIR(before[prefix][0]):
        sys.exit(f'Expected removal is not a source directory: {prefix}')
    if prefix in after:
        sys.exit(f'Expected removal is still present: {prefix}')
    before = {path: data for path, data in before.items()
              if path != prefix and not path.startswith(prefix + '/')}
before_links = {tuple(path for path in group if path in before) for group in before_links}
before_links = {group for group in before_links if len(group) > 1}
missing = sorted(before.keys() - after.keys())
extra = sorted(after.keys() - before.keys())
changed = sorted(path for path in before.keys() & after.keys() if before[path] != after[path])
if missing or extra or changed or before_links != after_links:
    sys.exit(f'Tree mismatch: missing={missing[:12]}, extra={extra[:12]}, '
             f'changed={changed[:12]}, hardlinks_equal={before_links == after_links}')
print(f'Verified {len(before)} paths: contents, modes, owners, symlinks, hardlinks, and xattrs')
