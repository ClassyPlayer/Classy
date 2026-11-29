/*
 * y1_testadc: /proc/tpd_testAdcCh for the Innioasis Y1 (stock kernel 3.4.5), same interface as the Y2 kernel.
 * Needs the Classy wheel firmware (y1_wheelfw.ko mode=install): regs 7/8 = pad mask, reg 9 = 0xa5, reg 5 = 2 keeps the
 * chip awake. /proc/tpd_testAdcCh is made only when the chip has it at load time, so that the app sees the pads only
 * when they work (the boot script loads the module again after it puts the firmware in). With the stock firmware
 * (reg 9 != 0xa5) a write of 1 also fails: there reg 5 <- 2 puts the chip to sleep after 3 s.
 *
 * write "1" -> chip reg 5 <- 2 (test mode), "0" -> reg 5 <- 0 (normal).
 * read      -> "Not in test mode\n", or "%d\n" of reg8 << 8 | reg7 (read from the chip on each read at offset 0).
 *
 * It calls the stock driver's own tpd_write_byte / tpd_read_byte (found with kallsyms_lookup_name), so it uses the
 * driver's I2C client (1-0051) and its mutex. /proc/tpd_y1_regs (root only, debug): regs 0-15 in hex.
 */
#include <linux/module.h>
#include <linux/kernel.h>
#include <linux/kallsyms.h>
#include <linux/proc_fs.h>
#include <linux/fs.h>
#include <linux/uaccess.h>
#include <linux/mutex.h>

#define PATCH_MARKER 0xa5

typedef int (*tpd_write_fn)(u8 reg, u8 val);
typedef u8 (*tpd_read_fn)(u8 reg);

static tpd_write_fn tpd_write;
static tpd_read_fn tpd_read;
static int test_mode;
/* The chip had the Classy wheel firmware at load time: tpd_testAdcCh exists */
static int has_pads;
static DEFINE_MUTEX(lock);

static ssize_t testadc_read(struct file *file, char __user *buf, size_t count, loff_t *ppos)
{
	char text[24];
	int len;

	if (*ppos > 0)
		return 0;
	mutex_lock(&lock);
	if (test_mode) {
		u8 lo = tpd_read(7);
		u8 hi = tpd_read(8);
		len = snprintf(text, sizeof(text), "%d\n", hi << 8 | lo);
	} else {
		len = snprintf(text, sizeof(text), "Not in test mode\n");
	}
	mutex_unlock(&lock);
	return simple_read_from_buffer(buf, count, ppos, text, len);
}

static ssize_t testadc_write(struct file *file, const char __user *buf, size_t count, loff_t *ppos)
{
	char text[16];
	size_t len = min(count, sizeof(text) - 1);
	int value, ret;
	u8 marker;

	if (copy_from_user(text, buf, len))
		return -EFAULT;
	text[len] = 0;
	ret = kstrtoint(text, 0, &value);
	if (ret)
		return ret;
	mutex_lock(&lock);
	marker = tpd_read(9);
	if (value && marker != PATCH_MARKER) {
		mutex_unlock(&lock);
		printk(KERN_INFO "y1_testadc: reg 9 = 0x%02x, not the patched firmware: no test mode\n", marker);
		return -ENODEV;
	}
	/* tpd_write_byte gives the bytes sent (2), or 0 / -1 when the write fails: then the mode stays as it was */
	ret = tpd_write(5, value ? 2 : 0);
	if (ret == 2)
		test_mode = value != 0;
	mutex_unlock(&lock);
	printk(KERN_INFO "y1_testadc: reg5 <- %d, ret %d\n", value ? 2 : 0, ret);
	return ret == 2 ? count : -EIO;
}

static ssize_t regs_read(struct file *file, char __user *buf, size_t count, loff_t *ppos)
{
	char text[16 * 3 + 2];
	int len = 0, reg;

	if (*ppos > 0)
		return 0;
	mutex_lock(&lock);
	for (reg = 0; reg < 16; reg++)
		len += snprintf(text + len, sizeof(text) - len, "%02x ", tpd_read(reg));
	mutex_unlock(&lock);
	text[len - 1] = '\n';
	return simple_read_from_buffer(buf, count, ppos, text, len);
}

static const struct file_operations testadc_fops = {
	.owner = THIS_MODULE,
	.read = testadc_read,
	.write = testadc_write,
	.llseek = default_llseek,
};

static const struct file_operations regs_fops = {
	.owner = THIS_MODULE,
	.read = regs_read,
	.llseek = default_llseek,
};

static int __init y1_testadc_init(void)
{
	tpd_write = (tpd_write_fn)kallsyms_lookup_name("tpd_write_byte");
	tpd_read = (tpd_read_fn)kallsyms_lookup_name("tpd_read_byte");
	printk(KERN_INFO "y1_testadc: tpd_write_byte %p, tpd_read_byte %p\n", tpd_write, tpd_read);
	if (!tpd_write || !tpd_read)
		return -ENOENT;
	if (!proc_create_data("tpd_y1_regs", 0400, NULL, &regs_fops, NULL))
		return -ENOMEM;
	has_pads = tpd_read(9) == PATCH_MARKER;
	printk(KERN_INFO "y1_testadc: Classy wheel firmware %s\n", has_pads ? "found" : "not found (no tpd_testAdcCh)");
	if (has_pads && !proc_create_data("tpd_testAdcCh", 0666, NULL, &testadc_fops, NULL)) {
		remove_proc_entry("tpd_y1_regs", NULL);
		return -ENOMEM;
	}
	return 0;
}

static void __exit y1_testadc_exit(void)
{
	remove_proc_entry("tpd_y1_regs", NULL);
	if (has_pads)
		remove_proc_entry("tpd_testAdcCh", NULL);
	if (test_mode)
		tpd_write(5, 0);
	printk(KERN_INFO "y1_testadc: unloaded\n");
}

module_init(y1_testadc_init);
module_exit(y1_testadc_exit);
MODULE_LICENSE("GPL");
MODULE_DESCRIPTION("Y1 wheel test mode: /proc/tpd_testAdcCh (patched wheel firmware)");
