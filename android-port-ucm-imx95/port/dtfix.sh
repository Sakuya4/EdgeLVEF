set -euo pipefail
cd ~/ucm95-sd
mkdir -p dtfix
cd dtfix
root=$HOME/android16
prod=$root/out/target/product/ucm_imx95
export PATH=$root/out/host/linux-x86/bin:$PATH
src=$root/vendor/nxp-opensource/kernel_imx/arch/arm64/boot/dts/freescale/ucm-imx95-sd.dts
dev=soc/42800000.bus/42860000.mmc
cp ../actual.dtb corrected.dtb
fdtput -t s corrected.dtb /firmware/android boot_devices_mmcblk1 "$dev"
for f in "$src" /mnt/d/AndroidBuild/dt95.sh;do
 if ! grep -q boot_devices_mmcblk1 "$f";then
 cp -n "$f" "$(basename "$f").original"
 sed -i "/compatible = \"android,firmware\";/a\\   boot_devices_mmcblk1 = \"$dev\";" "$f"
 fi
done
for p in vendor_boot system vendor product system_ext vendor_dlkm system_dlkm boot init_boot; do ln -sf "$prod/$p.img" "$p.img";done
mkdtimg create dtbo.img --page_size=2048 corrected.dtb
avbtool add_hash_footer --image dtbo.img --partition_size 4194304 --partition_name dtbo --prop com.android.build.dtbo.fingerprint:$(cat "$prod/build_fingerprint.txt")
avbtool extract_public_key --key "$root/external/avb/test/data/testkey_rsa4096.pem" --output boot.avbpubkey
args=""
for p in vendor_boot system vendor product system_ext vendor_dlkm system_dlkm dtbo;do args="$args --include_descriptors_from_image $p.img";done
avbtool make_vbmeta_image --chain_partition boot:2:boot.avbpubkey --chain_partition init_boot:3:boot.avbpubkey $args --algorithm SHA256_RSA4096 --key "$root/device/nxp/common/security/testkey_rsa4096.pem" --padding_size 4096 --rollback_index 0 --output vbmeta.img
truncate -s 65536 vbmeta.img
avbtool verify_image --image vbmeta.img --follow_chain_partitions > verification.txt
python3 - <<'PY'
from pathlib import Path
import struct
b=Path('dtbo.img').read_bytes()
n,i=struct.unpack_from('>II',b,32)
assert b[i:i+n]==Path('corrected.dtb').read_bytes()
PY
test "$(fdtget corrected.dtb /firmware/android boot_devices_mmcblk1)" = "$dev"
test "$(fdtget corrected.dtb /soc/bus@42800000/mmc@42850000 status)" = disabled
test "$(fdtget corrected.dtb /soc/bus@42800000/mmc@42860000 status)" = okay
cp dtbo.img vbmeta.img verification.txt ../sd-layout.json /mnt/d/AndroidBuild/dtfix/
sha256sum dtbo.img vbmeta.img "$prod"/{dtbo,vbmeta}.img
