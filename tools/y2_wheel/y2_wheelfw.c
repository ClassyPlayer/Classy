/*
 * y2_wheelfw: puts the Classy wheel firmware into the wheel controller of the Innioasis Y2 (stock kernel 3.4.67),
 * with the stock kernel's own update functions (spt511x_*, the controller's programming port 0-0060).
 *
 * The Classy wheel firmware is the stock one (the kernel's spt511x_firmware) with two changes, made here at run time:
 * - the I2C read of the regs after the stock ones: a marker, the controller's own wheel angle (RAM 0x12: 0..199 for
 *   each turn, 0xff = no thumb) and the low 16 bits of the 15 pad signals (RAM 0x21 + 4 * pad + 2 and + 3, high byte
 *   first). The stock regs and all writes stay as they are;
 * - the test mode (reg 5 = 2) also computes the wheel angle; the stock firmware computes it only for its step keys.
 * The buttons and the step keys stay as they are.
 *
 * Two wheel firmwares of the stock kernels are known (firmwares[]): the tag in the kernel says which one this is.
 * The same two changes go into each one, at its own addresses:
 * - 20251218 (regs 0..8): reg 9 = 0xa6 (marker), reg 10 = the angle, regs 11..40 = the pad signals;
 * - 20260810 (regs 0..10: it has its own regs 9 and 10, the touch threshold): reg 11 = 0xa7 (marker), reg 12 = the
 *   angle, regs 13..42 = the pad signals.
 *
 * insmod y2_wheelfw.ko mode=probe   : reads the version tag and compares the flash; writes nothing.
 * insmod y2_wheelfw.ko mode=install : erases the tag, writes and verifies the Classy firmware, writes the stock tag back.
 *                                     Writes nothing when the Classy firmware and the stock tag are there.
 * insmod y2_wheelfw.ko mode=trial   : as install, but the tag stays erased: the next boot puts the stock firmware back.
 * insmod y2_wheelfw.ko mode=stock   : erases the tag, writes and verifies the stock firmware, writes the stock tag back.
 * The tag is erased first: if a write fails or stops, the kernel writes the stock firmware at the next boot.
 * It writes nothing on a kernel with another tag or firmware, or when the Classy firmware that it makes is not the
 * checked one (classy_crc).
 * The code that is the same for the Y1 is in tools/wheel_kmod/wheelfw_head.h and wheelfw_main.h.
 */
#define WFW_NAME "y2_wheelfw"
#define WFW_MODEL "Y2"
#define WFW_INIT y2_wheelfw_init
/* The firmware of this kernel (firmwares[], found by WFW_PICK) */
#define STOCK_LEN (kfw->stock_len)
#define STOCK_CRC (kfw->stock_crc)
#define CLASSY_LEN (kfw->classy_len)
#define CLASSY_CRC (kfw->classy_crc)
#define CLASSY_MAX 0xfa0	/* the longest Classy firmware */
#define RESET_GPIO 56
#include "wheelfw_head.h"

/*
 * The wheel firmware 20251218 (the kernel of the Classy base ROM, 2026-06-03)
 */
static const struct change changes_20251218[] = {
	/* Main loop, test mode (reg 5 = 2), before the mask goes to regs 7/8: MOV A,R5; MOV R0,#7c -> LCALL 0f40
	 * (the stock firmware computes the wheel angle only in normal mode) */
	{ 0x07f7, 3, { 0xed, 0x78, 0x7c }, { 0x12, 0x0f, 0x40 } },
	/* Read, address phase: ACALL 0e77; JNC 0ddd -> NOPs (the new helper checks the register) */
	{ 0x0dcf, 4, { 0xd1, 0x77, 0x50, 0x0a }, { 0x00, 0x00, 0x00, 0x00 } },
	/* MOV A,#75; ADD A,D15; MOV R0,A; MOV A,@R0; MOV D17,A; SJMP 0de0 -> LCALL 0f00; SJMP 0de0 */
	{ 0x0dd3, 9, { 0x74, 0x75, 0x25, 0x15, 0xf8, 0xe6, 0xf5, 0x17, 0x80 },
	  { 0x12, 0x0f, 0x00, 0x80, 0x08, 0x00, 0x00, 0x00, 0x00 } },
	/* Register pointer write: ACALL 0e77; JNC 0e65 -> NOPs (then SJMP 0e5b as before) */
	{ 0x0e13, 4, { 0xd1, 0x77, 0x50, 0x4e }, { 0x00, 0x00, 0x00, 0x00 } },
	/* Read, data phase: ACALL 0e77; JNC 0e65 -> NOPs */
	{ 0x0e57, 4, { 0xd1, 0x77, 0x50, 0x0a }, { 0x00, 0x00, 0x00, 0x00 } },
	/* MOV A,#75; ADD A,D15; MOV R0,A; MOV A,@R0; MOV D17,A; SJMP 0e72 -> LCALL 0f00; SJMP 0e72 */
	{ 0x0e5b, 9, { 0x74, 0x75, 0x25, 0x15, 0xf8, 0xe6, 0xf5, 0x17, 0x80 },
	  { 0x12, 0x0f, 0x00, 0x80, 0x12, 0x00, 0x00, 0x00, 0x00 } },
};

/* The new read helper at 0x0f00 (free flash after the stock firmware). In: D15 = register. Out: D17 = its value.
 * Interrupt context (register bank 1, PSW saved by the ISR); uses A and R0 only, as the code that it replaces. */
static const u8 read_helper_20251218[] = {
	0xe5, 0x15,		/* 0f00 MOV A,D15 */
	0xc3,			/* 0f02 CLR C */
	0x94, 0x09,		/* 0f03 SUBB A,#09 */
	0x50, 0x08,		/* 0f05 JNC 0f0f           reg >= 9 */
	0x74, 0x75,		/* 0f07 MOV A,#75          regs 0..8: RAM 0x75 + reg, as before */
	0x25, 0x15,		/* 0f09 ADD A,D15 */
	0xf8,			/* 0f0b MOV R0,A */
	0xe6,			/* 0f0c MOV A,@R0 */
	0x80, 0x24,		/* 0f0d SJMP 0f33 */
	0x70, 0x04,		/* 0f0f JNZ 0f15 */
	0x74, 0xa6,		/* 0f11 MOV A,#a6          reg 9: marker of this version (y2_wheelangle.c) */
	0x80, 0x1e,		/* 0f13 SJMP 0f33 */
	0x14,			/* 0f15 DEC A */
	0x70, 0x04,		/* 0f16 JNZ 0f1c */
	0xe5, 0x12,		/* 0f18 MOV A,D12          reg 10: wheel angle 0..199, 0xff = no touch */
	0x80, 0x17,		/* 0f1a SJMP 0f33 */
	0x14,			/* 0f1c DEC A              k = reg - 11 */
	0xc3,			/* 0f1d CLR C */
	0x94, 0x1e,		/* 0f1e SUBB A,#1e */
	0x50, 0x0f,		/* 0f20 JNC 0f31           reg > 40 */
	0x24, 0x1e,		/* 0f22 ADD A,#1e          A = k */
	0xf8,			/* 0f24 MOV R0,A */
	0x28,			/* 0f25 ADD A,R0           2k */
	0x24, 0x23,		/* 0f26 ADD A,#23 */
	0xc8,			/* 0f28 XCH A,R0           R0 = 0x23 + 2k, A = k */
	0x54, 0x01,		/* 0f29 ANL A,#01 */
	0x60, 0x01,		/* 0f2b JZ 0f2e */
	0x18,			/* 0f2d DEC R0             odd k: low byte = 0x21 + 4 * (k / 2) + 3 */
	0xe6,			/* 0f2e MOV A,@R0 */
	0x80, 0x02,		/* 0f2f SJMP 0f33 */
	0x74, 0xff,		/* 0f31 MOV A,#ff */
	0xf5, 0x17,		/* 0f33 MOV D17,A */
	0x22,			/* 0f35 RET */
};

/* At 0x0f40: in test mode, also compute the wheel angle (0x0932, as normal mode does at 0x084c) into RAM 0x12.
 * Main loop context (register bank 0). In normal mode 0x0845 writes RAM 0x12 again before it uses it. */
static const u8 angle_helper_20251218[] = {
	0xc0, 0x04,		/* 0f40 PUSH 04            R4, R5 = the pad mask */
	0xc0, 0x05,		/* 0f42 PUSH 05 */
	0x12, 0x09, 0x32,	/* 0f44 LCALL 0932         R7 = angle 0..199, 0xff = no touch */
	0x8f, 0x12,		/* 0f47 MOV D12,R7 */
	0xd0, 0x05,		/* 0f49 POP 05 */
	0xd0, 0x04,		/* 0f4b POP 04 */
	0xed,			/* 0f4d MOV A,R5           the two replaced instructions */
	0x78, 0x7c,		/* 0f4e MOV R0,#7c */
	0x22,			/* 0f50 RET */
};

/*
 * The wheel firmware 20260810 (the kernels of stock 3.2.1, 2026-08-14, and of stock 3.2.4 and 3.2.8, 2026-08-19).
 * Its I2C slave is the code of 20251218 moved by 0x65, and its angle code (0x0997) gives the same result. The
 * differences that count here: the regs are at RAM 0x79 (not 0x75) and there are 11 of them (reg 9 = a command of the
 * host, 1..3: the touch threshold 3000, 5000 or 7000; reg 10 = the threshold now), so the Classy regs start at 11;
 * and the main loop keeps the pad mask in RAM 0x61/0x62 (not in R4/R5), which the angle code does not change, so the
 * new code saves no register.
 */
static const struct change changes_20260810[] = {
	/* Main loop, test mode (reg 5 = 2), before the mask goes to regs 7/8: MOV A,D62; MOV R0,#80 -> LCALL 0f96; NOP */
	{ 0x07fd, 4, { 0xe5, 0x62, 0x78, 0x80 }, { 0x12, 0x0f, 0x96, 0x00 } },
	/* Read, address phase: ACALL 0edc; JNC 0e42 -> NOPs (the new helper checks the register) */
	{ 0x0e34, 4, { 0xd1, 0xdc, 0x50, 0x0a }, { 0x00, 0x00, 0x00, 0x00 } },
	/* MOV A,#79; ADD A,D15; MOV R0,A; MOV A,@R0; MOV D17,A; SJMP 0e45 -> LCALL 0f60; SJMP 0e45 */
	{ 0x0e38, 9, { 0x74, 0x79, 0x25, 0x15, 0xf8, 0xe6, 0xf5, 0x17, 0x80 },
	  { 0x12, 0x0f, 0x60, 0x80, 0x08, 0x00, 0x00, 0x00, 0x00 } },
	/* Register pointer write: ACALL 0edc; JNC 0eca -> NOPs (then SJMP 0ec0 as before) */
	{ 0x0e78, 4, { 0xd1, 0xdc, 0x50, 0x4e }, { 0x00, 0x00, 0x00, 0x00 } },
	/* Read, data phase: ACALL 0edc; JNC 0eca -> NOPs */
	{ 0x0ebc, 4, { 0xd1, 0xdc, 0x50, 0x0a }, { 0x00, 0x00, 0x00, 0x00 } },
	/* MOV A,#79; ADD A,D15; MOV R0,A; MOV A,@R0; MOV D17,A; SJMP 0ed7 -> LCALL 0f60; SJMP 0ed7 */
	{ 0x0ec0, 9, { 0x74, 0x79, 0x25, 0x15, 0xf8, 0xe6, 0xf5, 0x17, 0x80 },
	  { 0x12, 0x0f, 0x60, 0x80, 0x12, 0x00, 0x00, 0x00, 0x00 } },
};

/* The new read helper at 0x0f60: as read_helper_20251218, with 11 stock regs at RAM 0x79 and its own marker. */
static const u8 read_helper_20260810[] = {
	0xe5, 0x15,		/* 0f60 MOV A,D15 */
	0xc3,			/* 0f62 CLR C */
	0x94, 0x0b,		/* 0f63 SUBB A,#0b */
	0x50, 0x08,		/* 0f65 JNC 0f6f           reg >= 11 */
	0x74, 0x79,		/* 0f67 MOV A,#79          regs 0..10: RAM 0x79 + reg, as before */
	0x25, 0x15,		/* 0f69 ADD A,D15 */
	0xf8,			/* 0f6b MOV R0,A */
	0xe6,			/* 0f6c MOV A,@R0 */
	0x80, 0x24,		/* 0f6d SJMP 0f93 */
	0x70, 0x04,		/* 0f6f JNZ 0f75 */
	0x74, 0xa7,		/* 0f71 MOV A,#a7          reg 11: marker of this version (y2_wheelangle.c) */
	0x80, 0x1e,		/* 0f73 SJMP 0f93 */
	0x14,			/* 0f75 DEC A */
	0x70, 0x04,		/* 0f76 JNZ 0f7c */
	0xe5, 0x12,		/* 0f78 MOV A,D12          reg 12: wheel angle 0..199, 0xff = no touch */
	0x80, 0x17,		/* 0f7a SJMP 0f93 */
	0x14,			/* 0f7c DEC A              k = reg - 13 */
	0xc3,			/* 0f7d CLR C */
	0x94, 0x1e,		/* 0f7e SUBB A,#1e */
	0x50, 0x0f,		/* 0f80 JNC 0f91           reg > 42 */
	0x24, 0x1e,		/* 0f82 ADD A,#1e          A = k */
	0xf8,			/* 0f84 MOV R0,A */
	0x28,			/* 0f85 ADD A,R0           2k */
	0x24, 0x23,		/* 0f86 ADD A,#23 */
	0xc8,			/* 0f88 XCH A,R0           R0 = 0x23 + 2k, A = k */
	0x54, 0x01,		/* 0f89 ANL A,#01 */
	0x60, 0x01,		/* 0f8b JZ 0f8e */
	0x18,			/* 0f8d DEC R0             odd k: low byte = 0x21 + 4 * (k / 2) + 3 */
	0xe6,			/* 0f8e MOV A,@R0 */
	0x80, 0x02,		/* 0f8f SJMP 0f93 */
	0x74, 0xff,		/* 0f91 MOV A,#ff */
	0xf5, 0x17,		/* 0f93 MOV D17,A */
	0x22,			/* 0f95 RET */
};

/* At 0x0f96: in test mode, also compute the wheel angle (0x0997, as normal mode does at 0x08b1) into RAM 0x12.
 * Main loop context (register bank 0). In normal mode 0x08aa writes RAM 0x12 again before it uses it. */
static const u8 angle_helper_20260810[] = {
	0x12, 0x09, 0x97,	/* 0f96 LCALL 0997         R7 = angle 0..199, 0xff = no touch */
	0x8f, 0x12,		/* 0f99 MOV D12,R7 */
	0xe5, 0x62,		/* 0f9b MOV A,D62          the two replaced instructions */
	0x78, 0x80,		/* 0f9d MOV R0,#80 */
	0x22,			/* 0f9f RET */
};

/* One stock wheel firmware, and the Classy firmware that comes from it */
static const struct wheel_fw {
	char tag[TAG_LEN + 1];		/* the version tag in the kernel (date and CRC-32) */
	u16 stock_len;			/* the bytes that the kernel's update writes */
	u32 stock_crc;			/* CRC-32 of those bytes; also the end of the tag */
	u16 classy_len;
	u32 classy_crc;			/* CRC-32 of the Classy firmware, as checked (tools/y2_wheel/README.md) */
	const struct change *change;	/* the changes of the stock firmware */
	u8 n_change;
	u16 read_addr, angle_addr;	/* the new code, in the free flash after the stock firmware */
	const u8 *read_helper, *angle_helper;
	u8 read_len, angle_len;
} firmwares[] = {
	{ "20251218_b9cdb6ae", 0xef3, 0xb9cdb6ae, 0xf51, 0x57813372, changes_20251218,
	  ARRAY_SIZE(changes_20251218),
	  0x0f00, 0x0f40, read_helper_20251218, angle_helper_20251218,
	  sizeof(read_helper_20251218), sizeof(angle_helper_20251218) },
	{ "20260810_74c50539", 0xf58, 0x74c50539, 0xfa0, 0xadd6be8e, changes_20260810,
	  ARRAY_SIZE(changes_20260810),
	  0x0f60, 0x0f96, read_helper_20260810, angle_helper_20260810,
	  sizeof(read_helper_20260810), sizeof(angle_helper_20260810) },
}, *kfw;

/* The firmware whose tag the kernel has, into kfw; 0 for another kernel */
static int pick_firmware(const u8 *tag)
{
	int i;

	for (i = 0; i < ARRAY_SIZE(firmwares) && !kfw; i++)
		if (!memcmp(tag, firmwares[i].tag, TAG_LEN) && firmwares[i].classy_len <= sizeof(classy_fw))
			kfw = &firmwares[i];
	return kfw != NULL;
}

#define WFW_PICK(tag) pick_firmware(tag)
#define changes (kfw->change)
#define N_CHANGES (kfw->n_change)

/* The new code into the free flash after the stock firmware */
#define PUT_HELPERS(image) do { \
	memcpy((image) + kfw->read_addr, kfw->read_helper, kfw->read_len); \
	memcpy((image) + kfw->angle_addr, kfw->angle_helper, kfw->angle_len); \
} while (0)

#include "wheelfw_main.h"

module_init(y2_wheelfw_init);
MODULE_LICENSE("GPL");
MODULE_DESCRIPTION("Y2: puts the Classy wheel firmware (wheel angle) into the wheel controller (one shot)");
