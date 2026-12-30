set -e
cd ~/ucm95-sd
cp out-stage/.config env-config.bak
python3 - <<'PY'
from pathlib import Path
p=Path('ub-stage/boot/image-fdt.c')
t=p.read_text()
assert t.count('int ret, fdt_ret, of_size;')==1
t=t.replace('int ret, fdt_ret, of_size;','int ret, fdt_ret, of_size;\n\tconst u32 reserved_size = fdt_totalsize(blob);')
k='	if (fdt_initrd(blob, *initrd_start, *initrd_end))'
assert k in t
p.write_text(t.replace(k,'''	/* Retain the space reserved by boot_relocate_fdt across board fixups. */
	if (fdt_totalsize(blob) < reserved_size &&
	    fdt_open_into(blob, blob, reserved_size))
		goto err;
	printf("FDT before initrd: %u bytes free\\n",
	       (unsigned)(fdt_totalsize(blob) - fdt_off_dt_strings(blob) - fdt_size_dt_strings(blob)));
'''+k))
PY
ub-stage/scripts/config --file out-stage/.config --set-val SYS_FDT_PAD 0x10000
export ARCH=arm CROSS_COMPILE=aarch64-linux-gnu-
make -C ub-stage O=$HOME/ucm95-sd/out-stage olddefconfig
grep '^CONFIG_SYS_FDT_PAD=0x10000' out-stage/.config
make -C ub-stage O=$HOME/ucm95-sd/out-stage -j6 u-boot.bin
bash pack-stage.sh
cmp -n 902144 mk-{trace,stage}/iMX95/flash.bin
test "$(fdtget out-stage/dts/dt.dtb /soc/bus@42800000/mmc@42850000 status)" = disabled
test "$(fdtget out-stage/dts/dt.dtb /soc/bus@42800000/mmc@42860000 status)" = okay
strings out-stage/u-boot.bin|grep -E 'bootcmd=boota mmc1|FDT before initrd'
cp mk-stage/iMX95/flash.bin /mnt/d/AndroidBuild/d8pad.bin
stat -c %s mk-stage/iMX95/flash.bin
