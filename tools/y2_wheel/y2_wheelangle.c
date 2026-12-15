/*
 * y2_wheelangle: /proc/tpd_wheelAngle for the Innioasis Y2 (stock kernel 3.4.67): where the thumb is on the wheel, as
 * the centre of the signals of 5 pads.
 *
 * Needs the Classy wheel firmware (y2_wheelfw.ko mode=install). After the stock regs it gives a marker, the
 * controller's own angle (0..199 for each turn, clockwise; 0xff = no thumb; the stock firmware computes it only for its
 * step keys, the Classy firmware also in the test mode of /proc/tpd_testAdcCh) and the signal of each of the 15 pads
 * (16 bits, high byte first). The known kernels have one of two stock wheel firmwares, so the Classy regs are at
 * different places (firmwares[]): the firmware in the kernel says which. The controller's angle uses only the
 * strongest pad and its two neighbours: it jumps 6-8 steps (13 deg) at each pad edge. So this module takes the
 * strongest pad from it, reads that pad and two neighbours on each side, and gives their weighted centre (signal above
 * a noise floor): even, with no jumps at the pad edges.
 *
 * /proc/tpd_wheelAngle (all can read): "<angle>\n", 0..599 for each turn (pad p at p * 40; pad 0 at 0), or "-1\n" with
 * no thumb (also when the controller sleeps). It exists only when the Classy wheel firmware is there at load time.
 * /proc/tpd_y2_regs (root only; the boot script reads it): regs 0-15 in hex, then a line "classy 1" when the
 * controller has the Classy wheel firmware of this kernel now, or "classy 0".
 *
 * It calls the stock driver's own tpd_read_byte (found with kallsyms_lookup_name), so it uses the driver's I2C client
 * (0-0051) and its mutex.
 */
#include <linux/module.h>
#include <linux/kernel.h>
#include <linux/kallsyms.h>
#include <linux/crc32.h>
#include <linux/proc_fs.h>
#include <linux/uaccess.h>

/* The Classy wheel firmware for each known stock one (y2_wheelfw.c makes it from the kernel's spt511x_firmware): the
 * length and the CRC-32 of that stock firmware, and the register and the value of the marker. The angle and the pad
 * signals are in the registers after the marker. A new firmware patch takes a new marker here and in y2_wheelfw.c.
 * Keep the shortest firmware first: the CRC of a longer one reads past the end of a shorter one. */
static const struct wheel_fw {
	u16 stock_len;
	u32 stock_crc;
	u8 marker_reg;
	u8 marker;
} firmwares[] = {
	{ 0xef3, 0xb9cdb6ae, 9, 0xa6 },		/* 20251218: stock regs 0..8 */
	{ 0xf58, 0x74c50539, 11, 0xa7 },	/* 20260810: stock regs 0..10 (9 and 10: its touch threshold) */
}, *kfw;
#define REG_ANGLE (kfw->marker_reg + 1)
#define REG_PADS (kfw->marker_reg + 2)
#define PADS 15
#define CHIP_STEPS 200
#define STEPS 600
/* A pad signal at rest is up to ~300 (a thumb: ~11000): the part above this counts. */
#define NOISE_FLOOR 400

typedef u8 (*tpd_read_fn)(u8 reg);
static tpd_read_fn tpd_read;
static int has_angle;

static int pad_signal(int pad)
{
	int reg = REG_PADS + 2 * ((pad + PADS) % PADS);

	return (s16)(tpd_read(reg) << 8 | tpd_read(reg + 1));
}

/* The angle (0..STEPS-1) of the thumb, or -1. */
static int wheel_angle(void)
{
	int a = tpd_read(REG_ANGLE), top, o, w, sw = 0, sx = 0, num;

	if (a >= CHIP_STEPS)
		return -1;
	/* The controller's angle is pad * 200 / 15: its strongest pad */
	top = (a * PADS + CHIP_STEPS / 2) / CHIP_STEPS % PADS;
	for (o = -2; o <= 2; o++) {
		w = pad_signal(top + o) - NOISE_FLOOR;
		if (w > 0) {
			sw += w;
			sx += w * o;
		}
	}
	if (sw <= 0)
		return a * STEPS / CHIP_STEPS;
	/* (top + sx / sw) pads, at STEPS / PADS for each pad, rounded */
	num = (STEPS / PADS) * (top * sw + sx) + STEPS * sw;
	return (num + sw / 2) / sw % STEPS;
}

static ssize_t angle_read(struct file *file, char __user *buf, size_t count, loff_t *ppos)
{
	char text[8];
	int len;

	len = sprintf(text, "%d\n", wheel_angle());
	return simple_read_from_buffer(buf, count, ppos, text, len);
}

/* True when the controller has the Classy wheel firmware of this kernel now (not when it sleeps: all regs 0xff) */
static int has_classy(void)
{
	return kfw && tpd_read(kfw->marker_reg) == kfw->marker;
}

static const struct file_operations angle_fops = {
	.owner = THIS_MODULE,
	.read = angle_read,
};

static ssize_t regs_read(struct file *file, char __user *buf, size_t count, loff_t *ppos)
{
	char text[16 * 3 + 16];
	int i, len = 0;

	for (i = 0; i < 16; i++)
		len += sprintf(text + len, "%02x%c", tpd_read(i), i == 15 ? '\n' : ' ');
	len += sprintf(text + len, "classy %d\n", has_classy());
	return simple_read_from_buffer(buf, count, ppos, text, len);
}

static const struct file_operations regs_fops = {
	.owner = THIS_MODULE,
	.read = regs_read,
};

static int __init y2_wheelangle_init(void)
{
	const u8 *stock_fw = (const u8 *)kallsyms_lookup_name("spt511x_firmware");
	int i;

	tpd_read = (tpd_read_fn)kallsyms_lookup_name("tpd_read_byte");
	if (!tpd_read) {
		printk(KERN_ERR "y2_wheelangle: tpd_read_byte not found\n");
		return -ENOENT;
	}
	for (i = 0; stock_fw && !kfw && i < ARRAY_SIZE(firmwares); i++)
		if ((crc32_le(~0, stock_fw, firmwares[i].stock_len) ^ ~0) == firmwares[i].stock_crc)
			kfw = &firmwares[i];
	if (!kfw)
		printk(KERN_ERR "y2_wheelangle: not a known Y2 kernel (its wheel firmware), no tpd_wheelAngle\n");
	if (!proc_create_data("tpd_y2_regs", 0400, NULL, &regs_fops, NULL))
		return -ENOMEM;
	has_angle = has_classy();
	if (kfw)
		printk(KERN_INFO "y2_wheelangle: Classy wheel firmware (reg %d = %02x) %s\n", kfw->marker_reg, kfw->marker,
		       has_angle ? "found" : "not found (no tpd_wheelAngle)");
	if (has_angle && !proc_create_data("tpd_wheelAngle", 0444, NULL, &angle_fops, NULL)) {
		remove_proc_entry("tpd_y2_regs", NULL);
		return -ENOMEM;
	}
	return 0;
}

static void __exit y2_wheelangle_exit(void)
{
	if (has_angle)
		remove_proc_entry("tpd_wheelAngle", NULL);
	remove_proc_entry("tpd_y2_regs", NULL);
}

module_init(y2_wheelangle_init);
module_exit(y2_wheelangle_exit);
MODULE_LICENSE("GPL");
MODULE_DESCRIPTION("Y2: /proc/tpd_wheelAngle, the wheel angle of the Classy wheel firmware");
