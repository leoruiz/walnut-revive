#!/bin/sh
set -eu
test "$#" -ge 2 && test "$#" -le 3 || { echo "Usage: sh repack-image.sh SOURCE.img OUTPUT.img [EXT4_BYTES]" >&2; exit 2; }
source=$(realpath "$1")
dest=$(realpath -m "$2")
bytes=${3:-2206998528}
case "$bytes" in ''|*[!0-9]*) echo 'Invalid ext4 size' >&2; exit 2 ;; esac
test "$bytes" -gt 0 && test "$bytes" -le 2408361984 && test "$((bytes % 4096))" -eq 0
cd "$(dirname "$0")"
test -f "$source"
test ! -e "$dest"
work=$(mktemp -d "$(dirname "$dest")/.repack.XXXXXX")
cleanup() {
    for mount in packed source; do
        if mountpoint -q "$work/$mount"; then sudo -n umount "$work/$mount" || return; fi
    done
    rm -f "$work/share-ext4.so" "$work/system.img"
    rmdir "$work/source" "$work/packed" "$work"
}
trap cleanup EXIT
mkdir "$work/source" "$work/packed"
gcc -Wall -Wextra -Werror -shared -fPIC share-ext4.c -o "$work/share-ext4.so" -lext2fs -ldl
e2fsck -fn "$source"
sudo -n fuse2fs -o ro,allow_other "$source" "$work/source"
mountpoint -q "$work/source"

# Default to the original ext4 payload size; leave old AVB data out.
truncate -s "$bytes" "$work/system.img"
sudo -n env LD_PRELOAD="$work/share-ext4.so" /usr/sbin/mke2fs -q -t ext4 -b 4096 \
    -I 256 -N 11040 -m 0 -L / -O none,ext_attr,dir_index,filetype,extent,sparse_super,large_file,huge_file,uninit_bg,dir_nlink,extra_isize \
    -d "$work/source" "$work/system.img"
dumpe2fs -h "$work/system.img" 2>/dev/null | grep -E '^Filesystem features:.*shared_blocks'
e2fsck -fn "$work/system.img"
sudo -n fuse2fs -o ro,allow_other "$work/system.img" "$work/packed"
mountpoint -q "$work/packed"
sudo -n python3 compare-ext4-trees.py "$work/source" "$work/packed"
sudo -n umount "$work/packed"
test "$(stat -c %s "$work/system.img")" -le 2408361984
mv -n "$work/system.img" "$dest"
test ! -e "$work/system.img"
stat -c 'Raw ext4 size: %s bytes' "$dest"
sha256sum "$dest"
