/*
 * y2_wheelangle: /proc/tpd_wheelAngle for the Innioasis Y2 (stock kernel 3.4.67): where the thumb is on the wheel, from
 * the wheel controller's own angle.
 *
 * Needs the Classy wheel firmware (y2_wheelfw.ko mode=install): reg 9 = 0xa6, reg 10 = the angle (0..199 for each turn,
 * clockwise; 0xff = no thumb). The stock firmware computes this angle only for its step keys; the Classy firmware also
 * computes it in the test mode of /proc/tpd_testAdcCh (Classy's Wheel Mode).
 *
 * /proc/tpd_wheelAngle (all can read): "<angle>\n", or "-1\n" with no thumb (also when the controller sleeps). It exists
 * only when the Classy wheel firmware is there at load time. /proc/tpd_y2_regs (root only, debug): regs 0-15 in hex.
 *
 * It calls the stock driver's own tpd_read_byte (found with kallsyms_lookup_name), so it uses the driver's I2C client
 * (0-0051) and its mutex.
 */
#include <linux/module.h>
#include <linux/kernel.h>
#include <linux/kallsyms.h>
#include <linux/proc_fs.h>
#include <linux/uaccess.h>

#define PATCH_MARKER 0xa6
#define REG_MARKER 9
#define REG_ANGLE 10
#define ANGLE_STEPS 200

typedef u8 (*tpd_read_fn)(u8 reg);
static tpd_read_fn tpd_read;
static int has_angle;

static ssize_t angle_read(struct file *file, char __user *buf, size_t count, loff_t *ppos)
{
	char text[8];
	u8 a = tpd_read(REG_ANGLE);
	int len = sprintf(text, "%d\n", a < ANGLE_STEPS ? a : -1);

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

	if (*ppos)
		return 0;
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
