/*
 * y2_adc: live reads of the battery ADC channels of the Innioasis Y2 (stock kernel 3.4.67, MT6582).
 *
 * The stock battery thread measures the charger's sense voltage and the battery voltage about every 10 s, and sysfs
 * (/sys/class/power_supply/battery/ISenseVoltage, batt_vol) shows its last numbers. The battery driver's own ADC
 * readers, read_adc_v_i_sense and read_adc_v_bat_sense (not exported), are found with kallsyms_lookup_name and called
 * at each read of the parameters:
 *
 * /sys/module/y2_adc/parameters/isense_mv: the voltage on the charger side of the sense resistor, in mV
 * /sys/module/y2_adc/parameters/vbat_mv:   the battery voltage, in mV
 *
 * (their difference follows the charge current, as ISenseVoltage - batt_vol does). -1 when a read fails. A read can still be wrong
 * now and then when it meets a read of the battery thread (about 1 in 6 s was, on a Y2): use the median of some reads.
 */
#include <linux/module.h>
#include <linux/kernel.h>
#include <linux/kallsyms.h>
#include <linux/mutex.h>

typedef int (*adc_fn)(void *data);
static adc_fn read_isense, read_vbat;
static DEFINE_MUTEX(adc_lock); /* one read of ours at a time; the battery thread has its own lock, if any (none is exported) */
static int samples = 5; /* the ADC averages this many conversions */
module_param(samples, int, 0600);

static int adc_get(adc_fn fn, char *buf)
{
	int data = samples;

	mutex_lock(&adc_lock);
	if (!fn || samples < 1 || samples > 32 || fn(&data) != 0)
		data = -1;
	mutex_unlock(&adc_lock);
	return scnprintf(buf, PAGE_SIZE, "%d\n", data);
}

static int isense_get(char *buf, const struct kernel_param *kp) { return adc_get(read_isense, buf); }
static int vbat_get(char *buf, const struct kernel_param *kp) { return adc_get(read_vbat, buf); }

static struct kernel_param_ops isense_ops = { .get = isense_get };
static struct kernel_param_ops vbat_ops = { .get = vbat_get };
module_param_cb(isense_mv, &isense_ops, NULL, 0444);
module_param_cb(vbat_mv, &vbat_ops, NULL, 0444);

static int __init y2_adc_init(void)
{
	read_isense = (adc_fn)kallsyms_lookup_name("read_adc_v_i_sense");
	read_vbat = (adc_fn)kallsyms_lookup_name("read_adc_v_bat_sense");
	if (!read_isense || !read_vbat) {
		printk(KERN_ERR "y2_adc: the ADC readers were not found\n");
		return -ENOENT;
	}
	printk(KERN_INFO "y2_adc: ready\n");
	return 0;
}

static void __exit y2_adc_exit(void) {}

module_init(y2_adc_init);
module_exit(y2_adc_exit);
MODULE_LICENSE("GPL");
MODULE_DESCRIPTION("Y2: live ADC reads (/sys/module/y2_adc/parameters)");
