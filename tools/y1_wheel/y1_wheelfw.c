/*
 * y1_wheelfw: puts the Classy wheel firmware into the wheel controller of the Innioasis Y1 (stock kernel 3.4.5,
 * type A and type B), with the stock kernel's own update functions (spt511x_*, the controller's programming port).
 *
 * The Classy wheel firmware is the stock one (the kernel's spt511x_firmware) with three changes, made here at run time:
 * - regs 7 and 8 give the pad mask (bit i = pad i touched, 8 pads), reg 9 gives 0xa5 (the module y1_testadc checks it);
 * - reg 5 = 2 (the test mode of /proc/tpd_testAdcCh) keeps the controller awake, as reg 5 = 0 does; the stock firmware
 *   goes to sleep 3 s after the last touch for each value other than 0.
 * The buttons and the wheel's step keys stay as they are.
 *
 * insmod y1_wheelfw.ko mode=probe   : reads the version tag and compares the flash; writes nothing.
 * insmod y1_wheelfw.ko mode=install : erases the tag, writes and verifies the Classy firmware, writes the stock tag back,
 *                                     so the kernel's update at boot sees "same version" and keeps it. Writes nothing
 *                                     when the Classy firmware and the stock tag are there.
 * insmod y1_wheelfw.ko mode=trial   : as install, but the tag stays erased: the next boot puts the stock firmware back.
 * insmod y1_wheelfw.ko mode=stock   : erases the tag, writes and verifies the stock firmware, writes the stock tag back.
 * The tag is erased first: if a write fails or stops, the kernel writes the stock firmware at the next boot.
 * The code that is the same for the Y2 is in tools/wheel_kmod/wheelfw_head.h and wheelfw_main.h.
 */
#define WFW_NAME "y1_wheelfw"
#define WFW_MODEL "Y1"
#define WFW_INIT y1_wheelfw_init
#define STOCK_LEN 0xf79		/* the bytes that the kernel's update writes */
#define STOCK_CRC 0xa32f5dd4	/* CRC-32 of those bytes; also the end of the stock tag */
#define CLASSY_LEN 0xfa0
#define RESET_GPIO 134
#include "wheelfw_head.h"

static const struct change changes[] = {
	/* Read limit of the I2C slave: regs 0..9 (was 0..6) */
	{ 0x0d38, 2, { 0x94, 0x07 }, { 0x94, 0x0a } },
	/* Read helper (MOV A,#7b; ADD A,D18; MOV R0,A; MOV A,@R0; MOV D1a,A; RET) -> LJMP 0f80 */
	{ 0x0d3f, 9, { 0x74, 0x7b, 0x25, 0x18, 0xf8, 0xe6, 0xf5, 0x1a, 0x22 },
	  { 0x02, 0x0f, 0x80, 0x00, 0x00, 0x00, 0x00, 0x00, 0x22 } },
	/* Mode: reg 5 != 1 acts as 0 (awake). MOV A,R7; ORL A,R6; JNZ +4 -> CLR A; NOP; NOP; NOP */
	{ 0x0965, 4, { 0xef, 0x4e, 0x70, 0x04 }, { 0xe4, 0x00, 0x00, 0x00 } },
};

/* The new read helper at 0x0f80 (in the free flash after the stock firmware). RAM 0x3e/0x3f: the pad mask of the
 * main loop (high/low byte; 0x0638 with flag 0x44 makes it from the touch status at XDATA 0xc829..0xc830). */
static const u8 read_helper[] = {
	0xe5, 0x18,		/* 0f80 MOV A,D18          register pointer */
	0xb4, 0x07, 0x04,	/* 0f82 CJNE A,#07,0f89 */
	0x85, 0x3f, 0x1a,	/* 0f85 MOV D1a,D3f        reg 7: mask low */
	0x22,			/* 0f88 RET */
	0xb4, 0x08, 0x04,	/* 0f89 CJNE A,#08,0f90 */
	0x85, 0x3e, 0x1a,	/* 0f8c MOV D1a,D3e        reg 8: mask high */
	0x22,			/* 0f8f RET */
	0xb4, 0x09, 0x04,	/* 0f90 CJNE A,#09,0f97 */
	0x75, 0x1a, 0xa5,	/* 0f93 MOV D1a,#a5        reg 9: marker */
	0x22,			/* 0f96 RET */
	0x74, 0x7b,		/* 0f97 MOV A,#7b          regs 0..6: RAM 0x7b + reg, as before */
	0x25, 0x18,		/* 0f99 ADD A,D18 */
	0xf8,			/* 0f9b MOV R0,A */
	0xe6,			/* 0f9c MOV A,@R0 */
	0xf5, 0x1a,		/* 0f9d MOV D1a,A */
	0x22,			/* 0f9f RET */
};

/* The new code into the free flash after the stock firmware */
#define PUT_HELPERS(fw) memcpy((fw) + 0x0f80, read_helper, sizeof(read_helper))

#include "wheelfw_main.h"

module_init(y1_wheelfw_init);
MODULE_LICENSE("GPL");
MODULE_DESCRIPTION("Y1: puts the Classy wheel firmware (pad mask) into the wheel controller (one shot)");
