set -eo pipefail
exec 2>&1
trap 'echo "SD U-Boot exit=$?"' EXIT
cd ~/ucm95-sd/uboot-v3
export ARCH=arm CROSS_COMPILE=aarch64-linux-gnu-
out=$HOME/ucm95-sd/sd-android
hdr=include/configs/ucm-imx95_android.h
test -f "$hdr" || cp include/configs/imx95_evk_android.h "$hdr"
dt=arch/arm/dts/ucm-imx95.dts
grep -q "usdhc1" "$dt" || echo '&usdhc1 { status = "disabled"; };' >> "$dt"
make O="$out" ucm-imx95_defconfig
cfg="$out/.config"
scripts/config --file "$cfg" -d ENV_IS_IN_MMC -e ENV_IS_NOWHERE -d SUPPORT_EMMC_BOOT -d DRAM_D4 -e DRAM_D8 -d DRAM_D16 -e LZ4 -e SPL_LZ4 -e APPEND_BOOTARGS -e VIRTUAL_AB_SUPPORT -e ANDROID_SUPPORT -e ANDROID_AB_SUPPORT -d FASTBOOT_UUU_SUPPORT -d IMX_TRUSTY_OS --set-val SYS_MMC_ENV_DEV 1 --set-str BOOTCOMMAND "boota mmc1"
make O="$out" olddefconfig
grep '^CONFIG_ANDROID_SUPPORT=y' "$cfg"
grep '^CONFIG_ENV_IS_NOWHERE=y' "$cfg"
grep '^CONFIG_DRAM_D8=y' "$cfg"
make O="$out" -j3 u-boot.bin spl/u-boot-spl.bin
for f in "$out"/{dts/dt.dtb,spl/u-boot-spl.dtb};do
 for alias in mmc0 mmc1; do
  path=$(fdtget "$f" /aliases "$alias")
  echo "$alias $path $(fdtget "$f" "$path" status)"
 done
done
