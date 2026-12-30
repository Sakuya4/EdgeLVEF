set -eo pipefail
log=/mnt/d/AndroidBuild/port95.log
exec >> "$log" 2>&1
trap 'echo "Product preparation / systemimage exit=$?"' EXIT
cd ~/android16/device/nxp/imx9
test ! -e ucm_imx95
cp -a evk_95 ucm_imx95
cd ucm_imx95
mv evk_95.mk ucm_imx95.mk
sed -i 's/^PRODUCT_NAME := evk_95/PRODUCT_NAME := ucm_imx95/;s/^PRODUCT_DEVICE := evk_95/PRODUCT_DEVICE := ucm_imx95/;s/^PRODUCT_MODEL := EVK_95/PRODUCT_MODEL := CompuLab UCM-iMX95/;s/^TARGET_BOOTLOADER_BOARD_NAME := EVK_95/TARGET_BOOTLOADER_BOARD_NAME := ucm_imx95/' ucm_imx95.mk
sed -i '/mmcblk0\/queue/d;s/export HOSTNAME evk_95/export HOSTNAME ucm_imx95/;/restart storageproxyd/d;/^service storageproxyd /,/^$/d' init.rc
sed -i '/mmcblk0rpmb/d' ueventd.nxp.rc
sed -i 's/^PRODUCT_IMX_TRUSTY := true/PRODUCT_IMX_TRUSTY := false/;/^BOARD_OTA_BOOTLOADERIMAGE/d' SharedBoardConfig.mk
sed -i '/^TARGET_BOARD_DTS_CONFIG +=/d;s/^TARGET_BOARD_DTS_CONFIG :=.*/TARGET_BOARD_DTS_CONFIG := imx95:ucm-imx95-sd.dtb/' BoardConfig.mk
sed -i '/^TARGET_BOOTLOADER_CONFIG +=/d;s/^TARGET_BOOTLOADER_CONFIG :=.*/TARGET_BOOTLOADER_CONFIG := imx95:ucm-imx95_defconfig/' UbootKernelBoardConfig.mk
echo 'PRODUCT_MAKEFILES += $(LOCAL_DIR)/ucm_imx95/ucm_imx95.mk' >> ../AndroidProducts.mk
echo 'COMMON_LUNCH_CHOICES += ucm_imx95-nxp_stable-userdebug' >> ../AndroidProducts.mk
bash /mnt/d/AndroidBuild/sd-dtb.sh
echo "UCM product staged. Waiting for host tool process before Android systemimage."
cd ~/android16
while pgrep -f '^bash /mnt/d/AndroidBuild/host95.sh' >/dev/null;do sleep 10;done
set +e
source build/envsetup.sh && lunch ucm_imx95-nxp_stable-userdebug && m -j3 systemimage
exit $?
