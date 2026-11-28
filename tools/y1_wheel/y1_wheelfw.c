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
 *                                     so the kernel's update at boot sees "same version" and keeps it.
 * insmod y1_wheelfw.ko mode=trial   : as install, but the tag stays erased: the next boot puts the stock firmware back.
 * insmod y1_wheelfw.ko mode=stock   : erases the tag, writes and verifies the stock firmware, writes the stock tag back.
 * The tag is erased first: if a write fails or stops, the kernel writes the stock firmware at the next boot.
 *
 * It stops, and writes nothing, if the kernel's firmware or tag is not the known stock one, or a patched place does not
 * have the expected bytes. The init always returns -EAGAIN after the work, so the module never stays loaded.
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

#define STOCK_LEN 0xf79		/* the bytes that the kernel's update writes */
#define STOCK_CRC 0xa32f5dd4	/* CRC-32 of those bytes; also the end of the stock tag */
#define CLASSY_LEN 0xfa0
#define TAG_ADDR 0x1100		/* EEPROM: the version tag that the kernel's update compares */
#define TAG_LEN 17
#define RESET_GPIO 134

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

static unsigned long need(const char *name, int *missing)
{
	unsigned long a = kallsyms_lookup_name(name);

	if (!a) {
		printk(KERN_ERR "y1_wheelfw: %s not found\n", name);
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
			printk(KERN_ERR "y1_wheelfw: unexpected bytes at 0x%04x, stop\n", c->addr);
			return -EINVAL;
		}
		memcpy(classy_fw + c->addr, c->new, c->len);
	}
	memcpy(classy_fw + 0x0f80, read_helper, sizeof(read_helper));
	return 0;
}

static void show_state(const char *when)
{
	u8 tag[TAG_LEN + 1], head[4];
	int r;

	memset(tag, 0, sizeof(tag));
	r = ee_read(TAG_ADDR, 0, tag, TAG_LEN);
	/* A flash read after the EEPROM read: the first flash reads after it do not give the flash (seen on a Y1) */
	memset(head, 0, sizeof(head));
	read_flash(0, head, sizeof(head));
	printk(KERN_INFO "y1_wheelfw: %s: tag read %d '%s'; flash %02x %02x %02x %02x = stock %d, classy %d (0 = same)\n",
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
		printk(KERN_INFO "y1_wheelfw: erase, write and verify: %d\n", r);
		if (!r)
			return 0;
	}
	return -EIO;
}

static int __init y1_wheelfw_init(void)
{
	int missing = 0, r, wait, install, trial, stock;
	unsigned long update;
	u32 crc;

	install = !strcmp(mode, "install");
	trial = !strcmp(mode, "trial");
	stock = !strcmp(mode, "stock");
	if (!install && !trial && !stock && strcmp(mode, "probe")) {
		printk(KERN_ERR "y1_wheelfw: unknown mode '%s'\n", mode);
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
		printk(KERN_ERR "y1_wheelfw: not the known Y1 kernel (firmware CRC %08x, tag %s), stop\n", crc,
		       stock_tag ? "found" : "not found");
		return -ENODEV;
	}
	if (make_classy_fw())
		return -EINVAL;
	printk(KERN_INFO "y1_wheelfw: mode %s, stock tag %.17s, classy firmware CRC %08x\n", mode, stock_tag,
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
	printk(KERN_INFO "y1_wheelfw: connect %d\n", r);
	if (r)
		goto out;
	r = unlock();
	if (r) {
		printk(KERN_ERR "y1_wheelfw: unlock %d\n", r);
		goto out;
	}
	show_state("before");
	if (install || trial || stock) {
		r = ee_erase(TAG_ADDR);
		printk(KERN_INFO "y1_wheelfw: tag erase %d\n", r);
		if (r)
			goto out;
		r = stock ? flash(stock_fw, STOCK_LEN) : flash(classy_fw, CLASSY_LEN);
		if (!r && !trial) {
			r = ee_write(TAG_ADDR, 0, stock_tag, TAG_LEN);
			printk(KERN_INFO "y1_wheelfw: tag write %d\n", r);
		}
		printk(KERN_INFO "y1_wheelfw: result %d\n", r);
		show_state("after");
	}
out:
	reboot_soft();
	/* As update_probe: the controller starts its firmware again (the reads at once after it fail) */
	msleep(100);
	return -EAGAIN;
}

module_init(y1_wheelfw_init);
MODULE_LICENSE("GPL");
MODULE_DESCRIPTION("Y1: puts the Classy wheel firmware (pad mask) into the wheel controller (one shot)");
