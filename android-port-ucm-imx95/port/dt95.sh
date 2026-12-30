set -e
cd ~/android16/vendor/nxp-opensource/kernel_imx
d=arch/arm64/boot/dts/freescale
mkdir -p "$d/ucm95"
cp ~/ucm95-sd/linux-compulab/arch/arm64/boot/dts/compulab/{ucm-imx95.dts,ucm-imx95-som.dts,ucm-imx95-pinctrl.dtsi,imx95-lvds.dtsi,imx95-wm8962.dtsi} "$d/ucm95/"
sed -i 's|../freescale/imx95.dtsi|../imx95.dtsi|' "$d"/ucm95/ucm-imx95-{pinctrl.dtsi,som.dts}
cat > "$d/ucm-imx95-sd.dts" <<'EOF'
#include "ucm95/ucm-imx95.dts"
&usdhc1 { status = "disabled"; };
&usdhc2 { status = "okay"; };
/ {
 firmware {
  android {
   compatible = "android,firmware";
   boot_devices_mmcblk1 = "soc/42800000.bus/42860000.mmc";
   vbmeta {
    compatible = "android,vbmeta";
    parts = "vbmeta,dtbo,boot,init_boot,system,vendor,vendor_dlkm,product";
   };
  };
 };
};
EOF
grep -q ucm-imx95-sd.dtb "$d/Makefile" || echo 'dtb-$(CONFIG_ARCH_MXC) += ucm-imx95-sd.dtb' >> "$d/Makefile"
cpp -nostdinc -undef -D__DTS__ -I scripts/dtc/include-prefixes -I include -x assembler-with-cpp "$d/ucm-imx95-sd.dts" > ~/ucm95-sd/test.dts
dtc -q -I dts -O dtb -o ~/ucm95-sd/test.dtb ~/ucm95-sd/test.dts
bash /mnt/d/AndroidBuild/sd-dtb.sh ~/ucm95-sd/test.dtb
