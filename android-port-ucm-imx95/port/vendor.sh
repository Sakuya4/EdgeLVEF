set -e
out=$HOME/ucm95-sd/usbfix
cd ~/android16
export PATH=$PWD/out/host/linux-x86/bin:/usr/bin:/bin
prod=out/target/product/ucm_imx95
cfg=$prod/obj/PACKAGING/vendor_intermediates
test -d "$out/vendor" || cp -a "$prod/vendor" "$out/vendor"
sed -i '/<name>android.hardware.oemlock<\/name>/{N;d;}' "$out/vendor/etc/vintf/manifest.xml"
python3 - "$out" <<'PY'
from pathlib import Path
import sys,xml.etree.ElementTree as et
p=Path(sys.argv[1])/'vendor/etc/vintf/manifest.xml'
t=et.parse(p)
for h in list(t.getroot()):
 if h.tag=='hal' and h.find('name') is None:t.getroot().remove(h)
t.write(p)
PY
sed -i '/enable vendor.oemlock-1-0-/d' "$out/vendor/etc/init/hw/init.nxp.rc"
build_image --input-directory-filter-file "$cfg/file_list.txt" "$out/vendor" "$cfg/vendor_image_info.txt" "$out/vendor.img" "$prod/system"
simg2img "$out/vendor.img" "$out/vendor.raw"
stat -c %s "$out/vendor.raw"
