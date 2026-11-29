/*
 * y2_wheelangle: /proc/tpd_wheelAngle for the Innioasis Y2 (stock kernel 3.4.67): where the thumb is on the wheel, as
 * the centre of the signals of 5 pads.
 *
 * Needs the Classy wheel firmware (y2_wheelfw.ko mode=install): reg 9 = 0xa6, reg 10 = the controller's own angle
 * (0..199 for each turn, clockwise; 0xff = no thumb; the stock firmware computes it only for its step keys, the Classy
 * firmware also in the test mode of /proc/tpd_testAdcCh), regs 11..40 = the signal of each of the 15 pads (16 bits, high
 * byte first). The controller's angle uses only the strongest pad and its two neighbours: it jumps 6-8 steps (13 deg) at
 * each pad edge. So this module takes the strongest pad from it, reads that pad and two neighbours on each side, and
 * gives their weighted centre (signal above a noise floor): even, with no jumps at the pad edges.
 *
 * /proc/tpd_wheelAngle (all can read): "<angle>\n", 0..599 for each turn (pad p at p * 40; pad 0 at 0), or "-1\n" with
 * no thumb (also when the controller sleeps). It exists only when the Classy wheel firmware is there at load time.
 * /proc/tpd_y2_regs (root only, debug): regs 0-15 in hex.
 *
 * It calls the stock driver's own tpd_read_byte (found with kallsyms_lookup_name), so it uses the driver's I2C client
 * (0-0051) and its mutex.
 */
#include <linux/module.h>
#include <linux/kernel.h>
#include <linux/kallsyms.h>
#include <linux/proc_fs.h>
#include <linux/uaccess.h>

/* The marker of this version of the Classy wheel firmware: a new firmware patch takes a new one (0xa7, ...) here, in
 * y2_wheelfw.c and in the boot script (app/src/y2/assets/wheel/boot.sh) */
#define PATCH_MARKER 0xa6
#define REG_MARKER 9
#define REG_ANGLE 10
#define REG_PADS 11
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

static const struct file_operations angle_fops = {
	.owner = THIS_MODULE,
	.read = angle_read,
};

static ssize_t regs_read(struct file *file, char __user *buf, size_t count, loff_t *ppos)
{
	char text[16 * 3 + 1];
	int i, len = 0;

	for (i = 0; i < 16; i++)
		len += sprintf(text + len, "%02x%c", tpd_read(i), i == 15 ? '\n' : ' ');
	return simple_read_from_buffer(buf, count, ppos, text, len);
}

static const struct file_operations regs_fops = {
	.owner = THIS_MODULE,
	.read = regs_read,
};

static int __init y2_wheelangle_init(void)
{
	tpd_read = (tpd_read_fn)kallsyms_lookup_name("tpd_read_byte");
	if (!tpd_read) {
		printk(KERN_ERR "y2_wheelangle: tpd_read_byte not found\n");
		return -ENOENT;
	}
	if (!proc_create_data("tpd_y2_regs", 0400, NULL, &regs_fops, NULL))
		return -ENOMEM;
	has_angle = tpd_read(REG_MARKER) == PATCH_MARKER;
	printk(KERN_INFO "y2_wheelangle: Classy wheel firmware %s\n", has_angle ? "found" : "not found (no tpd_wheelAngle)");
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
