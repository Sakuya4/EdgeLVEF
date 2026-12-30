set -eu
mkdir -p wifi95
cd wifi95
out=$PWD
src=/mnt/d/AndroidBuild/summit95/lib/firmware/nxp
test -d vendor || cp -a ../usbfix/vendor .
mkdir -p vendor/firmware/nxp
mv -n vendor/firmware/sduart_nw61x_v1.bin.se ../wifi95/orig.bin 2>/dev/null || true
cp "$src"/rgpower* vendor/firmware/nxp/
cp "$src"/sduart_nw61x_v1.18.99.3.p21.15.1.bin.se vendor/firmware/nxp/sduart_nw61x_v1.bin.se
sed '/^SDIW612 = {/a\    wfd_name=p2p' "$src"/wifi_prod_params.conf > vendor/firmware/wifi_mod_para.conf
chmod 644 vendor/firmware/nxp/*
cd ~/android16
export PATH=$PWD/out/host/linux-x86/bin:/usr/bin:/bin
prod=out/target/product/ucm_imx95
cfg=$prod/obj/PACKAGING/vendor_intermediates
grep -v 'firmware/sduart_nw61x_v1.bin.se' "$cfg/file_list.txt" > "$out/files"
(cd "$out/vendor";find firmware/nxp -type f)>>"$out/files"
sed '/use_dynamic_partition_size/d' "$cfg/vendor_image_info.txt" > "$out/info"
echo vendor_size=$((379584*512)) >> "$out/info"
build_image --input-directory-filter-file "$out/files" "$out/vendor" "$out/info" "$out/vendor.img" "$prod/system"
cd "$out"
simg2img vendor.img vendor.raw
stat -c %s vendor.raw
test "$(stat -c %s vendor.raw)" = "$((379584*512))"
cp ../usbfix/{dtbo.img,corrected.dtb} .
sed -e '/^cp ..\/dtfix/d' -e '/^fdtput/d' -e '/^mkdtimg/d' -e '/^avbtool add_hash_footer/d' -e '/^cp dtbo.img/d' ../usbfix/repack.sh > pack.sh
bash pack.sh
mkdir -p /mnt/d/AndroidBuild/wifi95
cp vendor.raw vbmeta.img verification.txt /mnt/d/AndroidBuild/wifi95/
