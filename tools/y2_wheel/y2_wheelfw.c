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
 */
#include <linux/module.h>
#include <linux/kernel.h>
#include <linux/kallsyms.h>
#include <linux/delay.h>
#include <linux/string.h>
#include <linux/crc32.h>

static char *mode = "probe";
module_param(mode, charp, 0);
MODULE_PARM_DESC(mode, "probe, install, trial or stock");

#define STOCK_LEN 0xef3		/* the bytes that the kernel's update writes */
#define STOCK_CRC 0xb9cdb6ae	/* CRC-32 of those bytes; also the end of the stock tag */
#define CLASSY_LEN 0xf51
#define TAG_ADDR 0x1100		/* EEPROM: the version tag that the kernel's update compares */
#define TAG_LEN 17
#define RESET_GPIO 56

typedef int (*fn_void)(void);
typedef int (*fn_flash)(u16 addr, const u8 *buf, u16 len);
typedef int (*fn_eeprom)(u16 addr, int zero, u8 *buf, int len);
typedef int (*fn_erase)(u16 addr);
typedef int (*fn_gpio)(unsigned long pin, unsigned long val);

static fn_void asu_connect, unlock, chip_erase, reboot_soft;
static fn_flash write_flash, read_flash, flash_verify;
static fn_eeprom ee_read, ee_write;
static fn_erase ee_erase;
static fn_gpio gpio_out;
static const u8 *stock_fw;
static u8 *stock_tag;
static u8 classy_fw[CLASSY_LEN];

/* One change of the stock firmware: the bytes at addr must be old[]; they become new[]. */
struct change {
	u16 addr;
	u8 len;
	u8 old[9];
	u8 new[9];
};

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
	0x74, 0xa6,		/* 0f11 MOV A,#a6          reg 9: marker */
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

static unsigned long need(const char *name, int *missing)
{
	unsigned long a = kallsyms_lookup_name(name);

	if (!a) {
		printk(KERN_ERR "y2_wheelfw: %s not found\n", name);
		*missing = 1;
	}
	return a;
}

static int is_tag(const u8 *t)
{
	int i;

	for (i = 0; i < 8; i++)
		if (t[i] < '0' || t[i] > '9')
			return 0;
	if (t[8] != '_')
		return 0;
	for (i = 9; i < TAG_LEN; i++)
		if (!((t[i] >= '0' && t[i] <= '9') || (t[i] >= 'a' && t[i] <= 'f')))
			return 0;
	return 1;
}

/* The tag that spt511x_firmware_update compares: a word of its literal pool that points to "YYYYMMDD_<crc>". */
static u8 *find_tag(unsigned long update)
{
	const u32 *w = (const u32 *)update;
	u8 *found = NULL;
	int i;

	for (i = 0; i < 0x400 / 4; i++) {
		u32 p = w[i];

		if (p < 0xc0008000 || p >= 0xc1000000)
			continue;
		if (!is_tag((const u8 *)p))
			continue;
		if (found && found != (u8 *)p)
			return NULL; /* two tags: not the known kernel */
		found = (u8 *)p;
	}
	return found;
}

static int make_classy_fw(void)
{
	int i;

	memcpy(classy_fw, stock_fw, STOCK_LEN);
	memset(classy_fw + STOCK_LEN, 0, CLASSY_LEN - STOCK_LEN);
	for (i = 0; i < ARRAY_SIZE(changes); i++) {
		const struct change *c = &changes[i];

		if (memcmp(classy_fw + c->addr, c->old, c->len)) {
			printk(KERN_ERR "y2_wheelfw: unexpected bytes at 0x%04x, stop\n", c->addr);
			return -EINVAL;
		}
		memcpy(classy_fw + c->addr, c->new, c->len);
	}
	memcpy(classy_fw + 0x0f00, read_helper, sizeof(read_helper));
	memcpy(classy_fw + 0x0f40, angle_helper, sizeof(angle_helper));
	return 0;
}

static void show_state(const char *when)
{
	u8 tag[TAG_LEN + 1], head[4];
	int r;

	memset(tag, 0, sizeof(tag));
	r = ee_read(TAG_ADDR, 0, tag, TAG_LEN);
	/* A flash read after the EEPROM read: the first flash reads after it do not give the flash (seen on a Y2) */
	memset(head, 0, sizeof(head));
	read_flash(0, head, sizeof(head));
	printk(KERN_INFO "y2_wheelfw: %s: tag read %d '%s'; flash %02x %02x %02x %02x = stock %d, classy %d (0 = same)\n",
	       when, r, is_tag(tag) ? (char *)tag : "-", head[0], head[1], head[2], head[3],
	       flash_verify(0, stock_fw, STOCK_LEN), flash_verify(0, classy_fw, CLASSY_LEN));
}

static int flash(const u8 *fw, u16 len)
{
	int r = -EIO, tries;

	for (tries = 0; tries < 3; tries++) {
		r = chip_erase();
		if (!r)
			r = write_flash(0, fw, len);
		if (!r)
			r = flash_verify(0, fw, len);
		printk(KERN_INFO "y2_wheelfw: erase, write and verify: %d\n", r);
		if (!r)
			return 0;
	}
	return -EIO;
}

static int __init y2_wheelfw_init(void)
{
	int missing = 0, r, wait, install, trial, stock;
	unsigned long update;
	u32 crc;

	install = !strcmp(mode, "install");
	trial = !strcmp(mode, "trial");
	stock = !strcmp(mode, "stock");
	if (!install && !trial && !stock && strcmp(mode, "probe")) {
		printk(KERN_ERR "y2_wheelfw: unknown mode '%s'\n", mode);
		return -EINVAL;
	}
	asu_connect = (fn_void)need("spt511x_asu_connect", &missing);
	unlock = (fn_void)need("spt511x_unlock", &missing);
	chip_erase = (fn_void)need("spt511x_chip_erase", &missing);
	reboot_soft = (fn_void)need("spt511x_reboot_soft", &missing);
	write_flash = (fn_flash)need("spt511x_write_flash", &missing);
	read_flash = (fn_flash)need("spt511x_read_flash", &missing);
	flash_verify = (fn_flash)need("spt511x_flash_verify", &missing);
	ee_read = (fn_eeprom)need("spt511x_eeprom_read", &missing);
	ee_write = (fn_eeprom)need("spt511x_eeprom_write", &missing);
	ee_erase = (fn_erase)need("spt511x_eeprom_erase", &missing);
	gpio_out = (fn_gpio)need("mt_set_gpio_out", &missing);
	stock_fw = (const u8 *)need("spt511x_firmware", &missing);
	update = need("spt511x_firmware_update", &missing);
	if (missing)
		return -ENOENT;

	crc = crc32_le(~0, stock_fw, STOCK_LEN) ^ ~0;
	stock_tag = find_tag(update);
	if (crc != STOCK_CRC || !stock_tag) {
		printk(KERN_ERR "y2_wheelfw: not the known Y2 kernel (firmware CRC %08x, tag %s), stop\n", crc,
		       stock_tag ? "found" : "not found");
		return -ENODEV;
	}
	if (make_classy_fw())
		return -EINVAL;
	printk(KERN_INFO "y2_wheelfw: mode %s, stock tag %.17s, classy firmware CRC %08x\n", mode, stock_tag,
	       crc32_le(~0, classy_fw, CLASSY_LEN) ^ ~0);

	/* As update_probe at boot: a reset pulse, then connect at once (the boot window of the controller) */
	for (wait = 0; wait <= 4; wait++) {
		gpio_out(RESET_GPIO, 1);
		msleep(10);
		gpio_out(RESET_GPIO, 0);
		msleep(10);
		gpio_out(RESET_GPIO, 1);
		if (wait)
			mdelay(wait);
		r = asu_connect();
		if (!r)
			break;
	}
	printk(KERN_INFO "y2_wheelfw: connect %d\n", r);
	if (r)
		goto out;
	r = unlock();
	if (r) {
		printk(KERN_ERR "y2_wheelfw: unlock %d\n", r);
		goto out;
	}
	show_state("before");
	if (install || trial || stock) {
		r = ee_erase(TAG_ADDR);
		printk(KERN_INFO "y2_wheelfw: tag erase %d\n", r);
		if (r)
			goto out;
		r = stock ? flash(stock_fw, STOCK_LEN) : flash(classy_fw, CLASSY_LEN);
		if (!r && !trial) {
			r = ee_write(TAG_ADDR, 0, stock_tag, TAG_LEN);
			printk(KERN_INFO "y2_wheelfw: tag write %d\n", r);
		}
		printk(KERN_INFO "y2_wheelfw: result %d\n", r);
		show_state("after");
	}
out:
	reboot_soft();
	/* As update_probe: the controller starts its firmware again (the reads at once after it fail) */
	msleep(100);
	return -EAGAIN;
}

module_init(y2_wheelfw_init);
MODULE_LICENSE("GPL");
MODULE_DESCRIPTION("Y2: puts the Classy wheel firmware (wheel angle at reg 10) into the wheel controller (one shot)");
