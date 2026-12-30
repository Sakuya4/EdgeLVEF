set -euo pipefail
cd /mnt/d/AndroidBuild/android-port
export PATH="$PWD/tools/usr/bin:$PATH" LD_LIBRARY_PATH="$PWD/tools/usr/lib/x86_64-linux-gnu"
if [ $# = 0 ]; then sha256sum -c board.sha256; fi
input=${1:-ucm-imx95.dtb}
out=/home/builder/ucm95-sd
mkdir -p "$out"
test "$(fdtget "$input" / compatible | cut -d' ' -f1)" = compulab,ucm-imx95
emmc=$(fdtget "$input" /aliases mmc0)
sd=$(fdtget "$input" /aliases mmc1)
test "$emmc" = /soc/bus@42800000/mmc@42850000
test "$sd" = /soc/bus@42800000/mmc@42860000
test "$(fdtget -t i "$input" "$emmc" bus-width)" = 8
fdtget "$input" "$emmc" non-removable >/dev/null
test "$(fdtget -t i "$input" "$sd" bus-width)" = 4
fdtget "$input" "$sd" cd-gpios >/dev/null
dtc -I dts -O dtb -o "$out/sd-only.dtbo" sd-only.dts
fdtoverlay -i "$input" -o "$out/ucm-imx95-sd.dtb" "$out/sd-only.dtbo"
test "$(fdtget "$out/ucm-imx95-sd.dtb" "$emmc" status)" = disabled
test "$(fdtget "$out/ucm-imx95-sd.dtb" "$sd" status)" = okay
echo "UCM-iMX95 Linux DTB: eMMC disabled, SD enabled. Bootloader not covered."
sha256sum "$out/ucm-imx95-sd.dtb"
