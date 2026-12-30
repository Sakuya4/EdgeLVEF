# Android 16 on CompuLab UCM-iMX95

This port boots Android 16 from microSD on the 8 GB UCM-iMX95 evaluation kit. The original Linux installation remains on eMMC. USB ADB and scrcpy provide a desktop display through P21. The probe guidance and LVEF app connected to a neoP42 over Wi-Fi Direct and received live MJPEG frames.

**Handoff status.** Runtime Wi-Fi configuration passed probe discovery, authorization and streaming. The persistent vendor and vbmeta update passed AVB checks and SD readback. Cold boot and automatic reconnection after that update still need a board test.

## Board changes

| Area | Implementation | Evidence |
|---|---|---|
| Boot | D8 memory configuration, SD boot, preserve FDT space before writing initrd properties | [U-Boot configuration](port/sdub.sh), [FDT fix](port/pad95.sh) |
| Android | NXP Android 16.0.0_1.2.0, ucm_imx95 userdebug target, SD host 42860000.mmc, eMMC host 42850000.mmc disabled | [Product](port/product95.sh), [device tree](port/dt95.sh), [SD checks](port/sd-dtb.sh) |
| USB | Set the P21 controller to peripheral mode and retain the SD boot path | [Device tree packaging](port/repack.sh) |
| Wi-Fi | SDIO3, Ezurio SONA NX611 module, SDIW612 driver configuration, regulatory power tables, p2p0 interface | [Vendor image](port/wifi95-final.sh), [AVB](verification/verification.txt), [readback](verification/write.log) |

The stock firmware transferred to the chip but timed out with firmwarestat=0x0. The CompuLab BSP selects Ezurio release 12.103.8.3. Its production configuration uses cntry_txpwr=2 with the matching rgpower files. The Android supplicant requested p2p0 while the driver exposed wfd0. Renaming the interface at runtime enabled discovery. The persistent configuration sets wfd_name=p2p at registration. The Wi-Fi fix required no further device tree changes.

## Check the board

1. Insert the Android card with power off. Attach the antennas, P3 debug cable and P21 USB. Hold SW2 while switching SW1 on for SD boot.
2. Check the following with only the target connected. Expect Android 16, boot completion 1 and verified boot green. Confirm wlan0 and p2p0 exist before scanning.

       adb devices -l
       adb shell getprop ro.build.version.release
       adb shell getprop sys.boot_completed
       adb shell getprop ro.boot.verifiedbootstate
       adb shell ip -br link
       adb shell svc wifi enable
       adb shell cmd wifi status
       scrcpy --no-audio --max-size=1280 --max-fps=30

3. Power on the P42. Open the app, select 連接探頭 and 搜尋探頭, select the probe and enter its license locally if requested. Check that p2p0 has an IPv4 address and MJPEG frames continue to arrive.

       adb shell ip -br addr
       adb logcat -s MJPEG:D

4. Exit the app and run adb shell reboot -p. Wait for Power down on COM4 (115200 8N1) before switching off.

## Performance on the board

| Workload | Samples | Mean latency | Process peak RSS |
|---|---:|---:|---:|
| Guidance, four 16-frame clips | 3 | 98.071 s/decision | 955.88 MiB |
| M5-G LVEF, 32 frames | 10 | 3.671 s/clip | 275.42 MiB |

The integrated 1.6 debug APK used CPU inference on synthetic inputs. Each test excludes one warm-up call. RSS includes the instrumentation process. The live P42 stream delivered 200 frames over 26.633 s (199 intervals, 7.47 frames/s), below the 13 FPS target. This rate measures frame reception. It does not measure guidance decisions.

The separate [NXP SSDlite MobileNetV2](https://huggingface.co/nxp/ssdlite-mobilenetv2-imx) benchmark averaged 4.937 ms with NEUTRON_ENABLE_ZERO_COPY=0 and partial delegation (1 of 27 graph nodes). The default zero-copy run crashed. The app did not use this accelerator. See [delegate log](benchmarks/npu2.txt).

Run python summarize95.py from benchmarks to regenerate [the CSV](benchmarks/imx95-performance.csv) from perf95.log. The Android instrumentation source belongs under app/src/androidTest/java/com/example/test2 in the matching app checkout.

## Build handoff

The port directory contains stage scripts from the WSL build workspace. These require the matching licensed BSP, CompuLab sources, prior build outputs and Android host tools. They are not a standalone build or disk flasher. Review local paths before use. No device credentials, APK, model weights, proprietary firmware or raw partition images are included.

- Original layout under the builder account uses ~/android16, ~/ucm95-sd and /mnt/d/AndroidBuild. Place sd-only.dts under /mnt/d/AndroidBuild/android-port with the board DTB and tools. The SD scripts expect this board layout.
- For the Wi-Fi update on an existing USB-enabled build, retain ~/ucm95-sd/usbfix/{vendor,corrected.dtb,dtbo.img,repack.sh}. Run bash port/fetch-firmware.sh from this folder to download and verify the [Ezurio release](https://github.com/Ezurio/SonaNX-Release-Packages/releases/tag/LRD-REL-12.103.8.3) under its terms. Run wifi95-final.sh with ~/ucm95-sd as the working directory. It builds vendor.raw and vbmeta.img and verifies the chain. The Wi-Fi stage preserves the prior DTBO.
- The recorded vendor extent is 194347008 bytes. Check the target GPT, active slot and logical partition extents independently before any write. Back up the card first. Never apply these images to eMMC.

[CompuLab hardware guide](https://mediawiki.compulab.com/w/index.php?title=UCM-iMX95%3A_Evaluation_Kit%3A_Hardware_Guide) · [Module reference, section 4.6](https://www.compulab.com/wp-content/uploads/2024/10/ucm-imx95_reference-guide_2024-10-28.pdf#page=22)
