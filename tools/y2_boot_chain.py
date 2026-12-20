#!/usr/bin/env python3
"""
y2_boot_chain.py

Puts the boot chain of an Innioasis stock firmware into the Y2 ROM, and checks the result.

The Y2 ROM (scripts/build-rom.sh y2) has the system and data images of its base (an Innioasis test build with
root ADB), and the preloader, lk.bin and kernel of the stock firmware. The stock preloader, lk.bin and kernel have
the stock partition table in their code (21 entries, with EBR2 and FAT; the base has 19). The kernel reads the
table that the flash tool writes from the scatter file (PMT) entry by entry, with no check of the names: with the
19 entries of the base, its EXPDB partition (where it writes a panic log) is the start of ANDROID (/system). So the
ROM also takes the stock scatter file, with ANDROID, CACHE and USRDATA 0x80000 bytes later than in the base.

boot:  a boot image (boot.img or recovery.img) with the kernel of one image and the ramdisk of another. The
       header is the one of the kernel's image, with the new ramdisk size and id (the SHA-1 of mkbootimg).
       The ramdisk of the base has what the stock one has not: /sbin/adbd, ro.secure=0, ro.adb.secure=0,
       persist.sys.usb.config=mtp,adb (root ADB), and the storage in /data/media (init.ssd.rc).
ebr:   EBR1 and EBR2 for the stock scatter file, from the stock EBR1. The stock EBR1 has ANDROID, CACHE, USRDATA
       (800 MB) and a link to EBR2 (FAT: the rest of the flash, the music of the stock firmware). The base keeps
       the music in /data/media, so USRDATA gets the rest of the flash (size 0xffffffff - start, as the base EBR1
       and the stock EBR2 have it; the kernel cuts it to the end of the flash), with no link and an empty EBR2.
check: exit 0 if the ROM folder has the expected boot chain, else 1 with one line for each fault:
       the SHA-256 of the preloader, of lk.bin, of the scatter file and of the kernel in boot.img and
       recovery.img; correct boot image headers; root ADB in the ramdisk of boot.img; MBR, EBR1 and EBR2 agree
       with the scatter file; each file of the scatter file is there and not larger than its partition.

Usage: y2_boot_chain.py boot <image with the kernel> <image with the ramdisk> <output image>
       y2_boot_chain.py ebr <stock EBR1> <output EBR1> <output EBR2>
       y2_boot_chain.py check <ROM folder> --preloader-sha256 H --lk-sha256 H --kernel-sha256 H --scatter-sha256 H
"""

import argparse
import gzip
import hashlib
import os
import struct
import sys

BOOT_MAGIC = b"ANDROID!"
# Kernel size and address, ramdisk size and address, second size and address, tags address, page size
BOOT_HEADER = struct.Struct("<8s8I")
BOOT_ID_OFFSET = 576
BOOT_ID_SIZE = 32
# MediaTek puts 512 bytes before the kernel and the ramdisk: magic, size of the data, name
MTK_MAGIC = 0x58881688
MTK_HEADER_SIZE = 512
SECTOR = 512
EBR_SIGNATURE = b"\x55\xaa"
EXTENDED = 0x05
LINUX = 0x83
# A partition to the end of the flash has this end, counted from the first EBR (ptgen of MediaTek)
END_OF_FLASH = 0xFFFFFFFF
# The lines of /default.prop and the files of the ramdisk that make root ADB with no key check
ROOT_ADB_PROPS = ("ro.secure=0", "ro.adb.secure=0", "ro.debuggable=1", "persist.sys.usb.config=mtp,adb")
ROOT_ADB_FILES = ("sbin/adbd",)
# The partitions with a number (mmcblk0pN): the MBR has the first EBR, PROTECT_F, PROTECT_S and SEC_RO;
# EBR1 has ANDROID, CACHE and USRDATA
MBR_PARTITIONS = ("EBR1", "PROTECT_F", "PROTECT_S", "SEC_RO")
EBR1_PARTITIONS = ("ANDROID", "CACHE", "USRDATA")


def read(path):
    with open(path, "rb") as f:
        return f.read()


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def pages(size, page):
    return (size + page - 1) // page * page


def boot_id(kernel, ramdisk, second):
    """The id of mkbootimg: the SHA-1 of each part and its size."""
    h = hashlib.sha1()
    for part in (kernel, ramdisk, second):
        h.update(part)
        h.update(struct.pack("<I", len(part)))
    return h.digest().ljust(BOOT_ID_SIZE, b"\0")


def split_boot(image):
    """Returns (header page, kernel, ramdisk, second) of a boot image. A read-back of the whole partition has
    zeros after the last part: they are not returned."""
    magic, kernel_size, _, ramdisk_size, _, second_size, _, _, page = BOOT_HEADER.unpack_from(image)
    if magic != BOOT_MAGIC:
        raise ValueError("not an Android boot image")
    if page not in (2048, 4096, 8192, 16384):
        raise ValueError("boot image page size %d" % page)
    parts = []
    pos = page
    for size in (kernel_size, ramdisk_size, second_size):
        if pos + size > len(image):
            raise ValueError("boot image is shorter than its header says")
        parts.append(image[pos:pos + size])
        pos += pages(size, page)
    return image[:page], parts[0], parts[1], parts[2]


def mtk_part(data, names):
    """Checks the MediaTek header of a kernel or ramdisk; returns the data after it."""
    magic, size = struct.unpack_from("<II", data)
    name = data[8:40].rstrip(b"\0").decode("ascii", "replace")
    if magic != MTK_MAGIC or size != len(data) - MTK_HEADER_SIZE or name not in names:
        raise ValueError("no MediaTek header (%s) with the size of the data" % " or ".join(names))
    return data[MTK_HEADER_SIZE:]


def make_boot(kernel_image, ramdisk_image):
    header, kernel, _, second = split_boot(kernel_image)
    _, _, ramdisk, _ = split_boot(ramdisk_image)
    mtk_part(kernel, ("KERNEL",))
    mtk_part(ramdisk, ("ROOTFS", "RECOVERY"))
    page = BOOT_HEADER.unpack_from(header)[8]
    header = bytearray(header)
    struct.pack_into("<I", header, 16, len(ramdisk))
    header[BOOT_ID_OFFSET:BOOT_ID_OFFSET + BOOT_ID_SIZE] = boot_id(kernel, ramdisk, second)
    out = bytes(header)
    for part in (kernel, ramdisk, second):
        out += part.ljust(pages(len(part), page), b"\0")
    return out


def cpio_files(archive):
    """Returns {name: data} of a cpio archive (newc), as the ramdisk has it."""
    files = {}
    pos = 0
    while pos + 110 <= len(archive):
        if archive[pos:pos + 6] not in (b"070701", b"070702"):
            raise ValueError("ramdisk is not a cpio archive (newc)")
        fields = [int(archive[pos + 6 + 8 * i:pos + 14 + 8 * i], 16) for i in range(13)]
        file_size, name_size = fields[6], fields[11]
        name = archive[pos + 110:pos + 110 + name_size - 1].decode("utf-8", "replace")
        start = (pos + 110 + name_size + 3) & ~3
        if name == "TRAILER!!!":
            break
        files[name] = archive[start:start + file_size]
        pos = (start + file_size + 3) & ~3
    return files


def partition_entries(sector):
    """Returns the 4 entries (type, first sector, sectors) of an MBR or EBR sector."""
    if len(sector) < SECTOR or sector[510:512] != EBR_SIGNATURE:
        raise ValueError("no partition table (55aa)")
    return [(sector[446 + 16 * i + 4],) + struct.unpack_from("<II", sector, 446 + 16 * i + 8) for i in range(4)]


def make_ebr(stock_ebr1):
    """Returns (EBR1, EBR2): the stock EBR1 with USRDATA to the end of the flash and no link to EBR2."""
    entries = partition_entries(stock_ebr1)
    if [e[0] for e in entries] != [LINUX, LINUX, LINUX, EXTENDED]:
        raise ValueError("stock EBR1 is not ANDROID, CACHE, USRDATA and a link to EBR2")
    ebr1 = bytearray(stock_ebr1[:SECTOR])
    usrdata = 446 + 16 * 2
    struct.pack_into("<I", ebr1, usrdata + 12, END_OF_FLASH - entries[2][1])
    ebr1[446 + 16 * 3:446 + 16 * 4] = b"\0" * 16
    ebr2 = b"\0" * 510 + EBR_SIGNATURE
    return bytes(ebr1), ebr2


def read_scatter(text):
    """Returns {partition name: {key: value}} of a scatter file."""
    partitions = {}
    current = None
    for line in text.splitlines():
        line = line.strip()
        if line.startswith("- "):
            line = line[2:]
            current = None
        key, sep, value = line.partition(":")
        if not sep:
            continue
        key, value = key.strip(), value.strip()
        if key == "partition_index":
            current = {}
        elif current is not None:
            current[key] = value
            if key == "partition_name":
                partitions[value] = current
    return partitions


def check_boot_image(path, kernel_sha256, ramdisk_name, root_adb):
    """Returns the faults of a boot image."""
    faults = []
    name = os.path.basename(path)
    image = read(path)
    header, kernel, ramdisk, second = split_boot(image)
    page = BOOT_HEADER.unpack_from(header)[8]
    if sha256(kernel) != kernel_sha256:
        faults.append("%s: the kernel is not the stock kernel (SHA-256 %s)" % (name, sha256(kernel)))
    mtk_part(kernel, ("KERNEL",))
    archive = gzip.decompress(mtk_part(ramdisk, (ramdisk_name,)))
    if header[BOOT_ID_OFFSET:BOOT_ID_OFFSET + BOOT_ID_SIZE] != boot_id(kernel, ramdisk, second):
        faults.append("%s: the id in the header is not the one of the kernel and the ramdisk" % name)
    size = page + sum(pages(len(part), page) for part in (kernel, ramdisk, second))
    if len(image) != size:
        faults.append("%s: %d bytes, but the header gives %d" % (name, len(image), size))
    if root_adb:
        files = cpio_files(archive)
        props = files.get("default.prop", b"").decode("utf-8", "replace").splitlines()
        for prop in ROOT_ADB_PROPS:
            key = prop.split("=")[0] + "="
            # init keeps the first value of a ro.* key
            if [line for line in props if line.startswith(key)][:1] != [prop]:
                faults.append("%s: /default.prop of the ramdisk has no %s (root ADB)" % (name, prop))
        for file in ROOT_ADB_FILES:
            if not files.get(file):
                faults.append("%s: the ramdisk has no /%s (root ADB)" % (name, file))
    return faults


def check_partition_table(folder, scatter):
    """Returns the faults of MBR, EBR1 and EBR2 against the scatter file."""
    faults = []

    def number(name, key):
        return int(scatter[name][key], 16)

    mbr = partition_entries(read(os.path.join(folder, "MBR")))
    ebr1 = partition_entries(read(os.path.join(folder, "EBR1")))
    ebr2 = partition_entries(read(os.path.join(folder, "EBR2")))
    # The addresses of the MBR count from the MBR; the ones of an EBR count from that EBR
    mbr_start = number("MBR", "physical_start_addr")
    ebr1_start = number("EBR1", "physical_start_addr")
    table = [(name, mbr_start, entry) for name, entry in zip(MBR_PARTITIONS, mbr)]
    table += [(name, ebr1_start, entry) for name, entry in zip(EBR1_PARTITIONS, ebr1)]
    for name, base, (kind, first, sectors) in table:
        if kind != (EXTENDED if name == "EBR1" else LINUX):
            faults.append("partition table: the entry of %s has type 0x%02x" % (name, kind))
        if base + first * SECTOR != number(name, "physical_start_addr"):
            faults.append("partition table: %s starts at 0x%x, the scatter file has %s"
                          % (name, base + first * SECTOR, scatter[name]["physical_start_addr"]))
        if name == "EBR1":
            to_end = sectors == END_OF_FLASH
        else:
            to_end = base + first * SECTOR - ebr1_start + sectors * SECTOR == END_OF_FLASH * SECTOR
        # The first EBR and USRDATA go to the end of the flash; the others have the size of the scatter file
        if name in ("EBR1", "USRDATA"):
            if not to_end:
                faults.append("partition table: %s does not go to the end of the flash" % name)
        elif sectors * SECTOR != number(name, "partition_size"):
            faults.append("partition table: %s has 0x%x bytes, the scatter file has %s"
                          % (name, sectors * SECTOR, scatter[name]["partition_size"]))
    if ebr1[3] != (0, 0, 0) or any(entry != (0, 0, 0) for entry in ebr2):
        faults.append("partition table: EBR1 has a fourth entry or EBR2 has an entry (there is no FAT partition)")
    return faults


def check(folder, hashes):
    faults = []

    def data_of(name):
        path = os.path.join(folder, name)
        if not os.path.isfile(path):
            faults.append("%s is missing" % name)
            return None
        return read(path)

    scatter_data = data_of("MT6582_Android_scatter.txt")
    if scatter_data is None:
        return faults
    if sha256(scatter_data) != hashes["scatter"]:
        faults.append("MT6582_Android_scatter.txt is not the stock scatter file (SHA-256 %s)" % sha256(scatter_data))
    scatter = read_scatter(scatter_data.decode("ascii", "replace"))
    for name, partition in scatter.items():
        if partition.get("is_download") != "true":
            continue
        path = os.path.join(folder, partition.get("file_name", ""))
        if not os.path.isfile(path):
            faults.append("%s (%s of the scatter file) is missing" % (partition.get("file_name"), name))
        elif os.path.getsize(path) > int(partition["partition_size"], 16):
            faults.append("%s is larger than the partition %s (%s)"
                          % (partition["file_name"], name, partition["partition_size"]))
    for key, partition, what in (("preloader", "PRELOADER", "preloader"), ("lk", "UBOOT", "lk.bin")):
        name = scatter.get(partition, {}).get("file_name", "")
        data = data_of(name) if name else None
        if data is not None and sha256(data) != hashes[key]:
            faults.append("%s is not the stock %s (SHA-256 %s)" % (name, what, sha256(data)))
    for name, ramdisk_name, root_adb in (("boot.img", "ROOTFS", True), ("recovery.img", "RECOVERY", False)):
        if os.path.isfile(os.path.join(folder, name)):
            try:
                faults += check_boot_image(os.path.join(folder, name), hashes["kernel"], ramdisk_name, root_adb)
            except (ValueError, OSError, EOFError, struct.error) as e:
                faults.append("%s: %s" % (name, e))
    try:
        if all(os.path.isfile(os.path.join(folder, name)) for name in ("MBR", "EBR1", "EBR2")):
            faults += check_partition_table(folder, scatter)
    except (ValueError, KeyError, struct.error) as e:
        faults.append("partition table: %s" % e)
    return faults


def main():
    parser = argparse.ArgumentParser(description="The stock boot chain of the Y2 ROM")
    commands = parser.add_subparsers(dest="command", required=True)
    boot = commands.add_parser("boot", help="boot image from the kernel of one image and the ramdisk of another")
    boot.add_argument("kernel_image")
    boot.add_argument("ramdisk_image")
    boot.add_argument("output")
    ebr = commands.add_parser("ebr", help="EBR1 and EBR2 for the stock scatter file, with no FAT partition")
    ebr.add_argument("stock_ebr1")
    ebr.add_argument("ebr1")
    ebr.add_argument("ebr2")
    checker = commands.add_parser("check", help="check the boot chain of a ROM folder")
    checker.add_argument("folder")
    for name in ("preloader", "lk", "kernel", "scatter"):
        checker.add_argument("--%s-sha256" % name, required=True)
    args = parser.parse_args()
    try:
        if args.command == "boot":
            image = make_boot(read(args.kernel_image), read(args.ramdisk_image))
            with open(args.output, "wb") as f:
                f.write(image)
            print("%s: %d bytes" % (args.output, len(image)))
        elif args.command == "ebr":
            ebr1, ebr2 = make_ebr(read(args.stock_ebr1))
            for path, sector in ((args.ebr1, ebr1), (args.ebr2, ebr2)):
                with open(path, "wb") as f:
                    f.write(sector)
        else:
            faults = check(args.folder, {name: getattr(args, name + "_sha256")
                                         for name in ("preloader", "lk", "kernel", "scatter")})
            for fault in faults:
                print("boot chain: %s" % fault, file=sys.stderr)
            return 1 if faults else 0
        return 0
    except (OSError, ValueError, EOFError, struct.error) as e:
        print("Error: %s" % e, file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
