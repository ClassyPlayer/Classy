/*
 * y2_wheelfw: puts the Classy wheel firmware into the wheel controller of the Innioasis Y2 (stock kernel 3.4.67),
 * with the stock kernel's own update functions (spt511x_*, the controller's programming port 0-0060).
 *
 * The Classy wheel firmware is the stock one (the kernel's spt511x_firmware) with two changes, made here at run time:
 * - the I2C read of regs 9 and up: reg 9 = 0xa6 (marker), reg 10 = the controller's own wheel angle (RAM 0x12: 0..199
 *   for each turn, 0xff = no thumb), regs 11..40 = the low 16 bits of the 15 pad signals (RAM 0x21 + 4 * pad + 2 and
 *   + 3, high byte first; for checks). Regs 0..8 and all writes stay as they are;
 * - the test mode (reg 5 = 2) also computes the wheel angle; the stock firmware computes it only for its step keys.
 * The buttons and the step keys stay as they are.
 *
 * insmod y2_wheelfw.ko mode=probe   : reads the version tag and compares the flash; writes nothing.
 * insmod y2_wheelfw.ko mode=install : erases the tag, writes and verifies the Classy firmware, writes the stock tag back.
 * insmod y2_wheelfw.ko mode=trial   : as install, but the tag stays erased: the next boot puts the stock firmware back.
 * insmod y2_wheelfw.ko mode=stock   : erases the tag, writes and verifies the stock firmware, writes the stock tag back.
 * The tag is erased first: if a write fails or stops, the kernel writes the stock firmware at the next boot.
 * The code that is the same for the Y1 is in tools/wheel_kmod/wheelfw_head.h and wheelfw_main.h.
 */
#define WFW_NAME "y2_wheelfw"
#define WFW_MODEL "Y2"
#define WFW_INIT y2_wheelfw_init
#define STOCK_LEN 0xef3		/* the bytes that the kernel's update writes */
#define STOCK_CRC 0xb9cdb6ae	/* CRC-32 of those bytes; also the end of the stock tag */
#define CLASSY_LEN 0xf51
#define RESET_GPIO 56
#include "wheelfw_head.h"

static const struct change changes[] = {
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
static const u8 read_helper[] = {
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
	0x74, 0xa6,		/* 0f11 MOV A,#a6          reg 9: marker of this version (y2_wheelangle.c, boot.sh) */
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
static const u8 angle_helper[] = {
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

/* The new code into the free flash after the stock firmware */
#define PUT_HELPERS(fw) do { \
	memcpy((fw) + 0x0f00, read_helper, sizeof(read_helper)); \
	memcpy((fw) + 0x0f40, angle_helper, sizeof(angle_helper)); \
} while (0)

#include "wheelfw_main.h"

module_init(y2_wheelfw_init);
MODULE_LICENSE("GPL");
MODULE_DESCRIPTION("Y2: puts the Classy wheel firmware (wheel angle at reg 10) into the wheel controller (one shot)");
