#!/bin/bash
# Add a precompiled SELinux policy for a Frame OS system image to this frame's
# own vendor partition, so first-stage init loads it instead of running secilc
# on every boot (about 7 s on Walnut). Init uses it only while the system and
# system_ext policy hashes match; any other system policy falls back to
# compiling, as before. See docs/install.md for producing POLICY on the frame.
#
# Outputs vendor.img (flash from fastbootd) and vbmeta_vendor.img, padded to
# the 4 MiB partition (flash from the bootloader's fastboot).
set -euo pipefail
test "$#" -eq 6 || {
    echo 'Usage: bash build-vendor.sh SYSTEM.img VENDOR_BACKUP.img POLICY AVBTOOL AVB_KEY OUT_DIR' >&2
    exit 2
}
system=$(realpath "$1")
vendor=$(realpath "$2")
policy=$(realpath "$3")
avbtool=$(realpath "$4")
key=$(realpath "$5")
out=$(realpath -m "$6")
test ! -e "$out"
echo '69783733ce5e198317b02a5567cc356e898c891de872f58a963e9d5c082973c6  '"$avbtool" | sha256sum -c --quiet -
test "$(stat -c %a "$key")" = 600 || { echo 'AVB key must be chmod 600' >&2; exit 1; }

SE=/etc/selinux/precompiled_sepolicy
CONTEXT=u:object_r:vendor_configs_file:s0
EPOCH=0x495c0780
VBMETA_PARTITION=4194304

mkdir -p "$(dirname "$out")"
work=$(mktemp -d "$(dirname "$out")/.vendor.XXXXXX")
cleanup() {
    for m in "$work/mnt-before" "$work/mnt-after"; do
        mountpoint -q "$m" 2>/dev/null && sudo -n umount "$m"
        rmdir "$m" 2>/dev/null || true
    done
    rm -rf "$work"
}
trap cleanup EXIT
fec="$work/bin/fec"
mkdir "$work/bin"
cc -O3 -Wall -Wextra -Werror "$(dirname "$0")/avb-fec.c" -o "$fec" -lfec -lcrypto
export PATH="$work/bin:$PATH"

# Read the vendor's own AVB layout instead of assuming one frame's values.
python3 "$avbtool" info_image --image "$vendor" >"$work/original-info.txt"
field() { awk -v k="$1" -F': *' '$1 ~ "^ *"k"$" {print $2; exit}' "$work/original-info.txt"; }
VENDOR_PARTITION=$(field 'Image size' | awk '{print $1}')
VENDOR_FS=$(field 'Original image size' | awk '{print $1}')
SALT=$(field 'Salt')
test "$(field 'Partition Name')" = vendor
test "$(field 'FEC num roots')" = 2
test "$(stat -c %s "$vendor")" -eq "$VENDOR_PARTITION" || { echo 'VENDOR_BACKUP must be the whole partition' >&2; exit 1; }
mapfile -t props < <(sed -nE "s/^ *Prop: (com\.android\.build\.vendor\.[a-z_]+) -> '(.*)'$/\1:\2/p" "$work/original-info.txt")
test "${#props[@]}" -gt 0
prop_args=()
for prop in "${props[@]}"; do prop_args+=(--prop "$prop"); done

debugfs -R "cat /system/etc/selinux/plat_sepolicy_and_mapping.sha256" "$system" >"$work/plat.sha256"
debugfs -R "cat /system/system_ext/etc/selinux/system_ext_sepolicy_and_mapping.sha256" "$system" >"$work/system_ext.sha256"
grep -qxE '[0-9a-f]{64}' "$work/plat.sha256"
grep -qxE '[0-9a-f]{64}' "$work/system_ext.sha256"
debugfs -R "stat /system/product/etc/selinux/product_sepolicy_and_mapping.sha256" "$system" 2>&1 \
    | grep -qF 'File not found by ext2_lookup'
head -c 4 "$policy" | od -An -tx1 | grep -q '8c ff 7c f9' || { echo 'POLICY is not a compiled SELinux policy' >&2; exit 1; }
printf '%s\0' "$CONTEXT" >"$work/context"

cp "$vendor" "$work/original.img"
python3 "$avbtool" erase_footer --image "$work/original.img"
test "$(stat -c %s "$work/original.img")" -eq "$VENDOR_FS"
cp "$work/original.img" "$work/vendor.img"
debugfs -R "ea_get -f $work/old-context $SE security.selinux" "$work/original.img"
cmp "$work/context" "$work/old-context"

existing=()
for f in "$SE" "$SE.plat_sepolicy_and_mapping.sha256" "$SE.system_ext_sepolicy_and_mapping.sha256" \
         "$SE.product_sepolicy_and_mapping.sha256"; do
    debugfs -R "stat $f" "$work/original.img" 2>&1 | grep -qF 'File not found by ext2_lookup' || existing+=("$f")
done
{
    for f in "${existing[@]}"; do echo "rm $f"; done
    echo "write $policy $SE"
    echo "write $work/plat.sha256 $SE.plat_sepolicy_and_mapping.sha256"
    echo "write $work/system_ext.sha256 $SE.system_ext_sepolicy_and_mapping.sha256"
    for f in "$SE" "$SE.plat_sepolicy_and_mapping.sha256" "$SE.system_ext_sepolicy_and_mapping.sha256"; do
        echo "sif $f mode 0100644"
        echo "sif $f uid 0"
        echo "sif $f gid 0"
        for t in atime ctime mtime crtime; do echo "sif $f $t $EPOCH"; done
        echo "ea_set -f $work/context $f security.selinux"
    done
    echo "ssv kbytes_written 1"
} >"$work/ops"
E2FSPROGS_FAKE_TIME=$((EPOCH)) debugfs -w -f "$work/ops" "$work/vendor.img"
e2fsck -fn "$work/vendor.img"
test "$(stat -c %s "$work/vendor.img")" -eq "$VENDOR_FS"

mkdir "$work/mnt-before" "$work/mnt-after"
sudo -n fuse2fs -o ro,allow_other "$work/original.img" "$work/mnt-before"
sudo -n fuse2fs -o ro,allow_other "$work/vendor.img" "$work/mnt-after"
sudo -n python3 "$(dirname "$0")/check-vendor-tree.py" "$work/mnt-before" "$work/mnt-after" \
    "$policy" "$work/plat.sha256" "$work/system_ext.sha256" "$CONTEXT"
sudo -n umount "$work/mnt-before" "$work/mnt-after"

python3 "$avbtool" add_hashtree_footer --image "$work/vendor.img" --partition_name vendor \
    --partition_size "$VENDOR_PARTITION" --hash_algorithm sha256 --block_size 4096 \
    --salt "$SALT" --fec_num_roots 2 "${prop_args[@]}"
python3 "$avbtool" make_vbmeta_image --output "$work/vbmeta_vendor.img" \
    --algorithm SHA256_RSA2048 --key "$key" \
    --include_descriptors_from_image "$work/vendor.img" --padding_size 4096
openssl pkey -in "$key" -pubout -out "$work/public.pem"
python3 "$avbtool" verify_image --image "$work/vbmeta_vendor.img" --key "$work/public.pem"
python3 "$avbtool" info_image --image "$work/vendor.img" >"$work/vendor-info.txt"
diff <(grep -vE 'Root Digest|Release String' "$work/original-info.txt") \
     <(grep -vE 'Root Digest|Release String' "$work/vendor-info.txt") \
    || { echo 'Vendor AVB layout differs from the original' >&2; exit 1; }
test "$(stat -c %s "$work/vendor.img")" -eq "$VENDOR_PARTITION"
offset=$(awk '/FEC offset:/ {print $3}' "$work/vendor-info.txt")
size=$(awk '/FEC size:/ {print $3}' "$work/vendor-info.txt")
"$fec" --verify "$work/vendor.img" "$offset" "$size"
python3 "$avbtool" info_image --image "$work/vbmeta_vendor.img" >"$work/vbmeta-info.txt"
diff <(grep 'Root Digest' "$work/vendor-info.txt") <(grep 'Root Digest' "$work/vbmeta-info.txt")
truncate -s "$VBMETA_PARTITION" "$work/vbmeta_vendor.img"

mkdir "$out"
mv "$work/vendor.img" "$work/vbmeta_vendor.img" "$out/"
sha256sum "$out/vendor.img" "$out/vbmeta_vendor.img"
