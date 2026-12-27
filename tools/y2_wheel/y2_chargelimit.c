/*
 * y2_chargelimit: a current limit for the charger of the Innioasis Y2 (stock kernel 3.4.67, MT6582).
 *
 * The stock kernel charges a wall charger at 1100 mA and gives no way to lower it (Charging_CallState only pauses the
 * charge). Its battery driver has set_bat_charging_current_limit(mA), which the thermal code uses (-1 = no limit); it is
 * not exported, so this module finds it with kallsyms_lookup_name.
 *
 * /sys/module/y2_chargelimit/parameters/ma (root): the limit in mA, -1 = none (the default). The driver rounds it down to
 * one of its steps. The limit is set again when the module is unloaded (-1).
 */
#include <linux/module.h>
#include <linux/kernel.h>
#include <linux/kallsyms.h>

typedef int (*limit_fn)(int ma);
static limit_fn set_limit;
static int ma = -1;

static int ma_set(const char *val, const struct kernel_param *kp)
{
	int v, err = kstrtoint(val, 10, &v);

	if (err)
		return err;
	if (v < -1 || v == 0 || v > 2000)
		return -EINVAL;
	/* insmod ... ma=N parses the parameter before init has found the function */
	if (set_limit)
		set_limit(v);
	ma = v;
	return 0;
}

static struct kernel_param_ops ma_ops = {
	.set = ma_set,
	.get = param_get_int,
};
module_param_cb(ma, &ma_ops, &ma, 0600);
MODULE_PARM_DESC(ma, "charge current limit in mA, -1 = none");

static int __init y2_chargelimit_init(void)
{
	set_limit = (limit_fn)kallsyms_lookup_name("set_bat_charging_current_limit");
	if (!set_limit) {
		printk(KERN_ERR "y2_chargelimit: set_bat_charging_current_limit not found\n");
		return -ENOENT;
	}
	if (ma != -1)
		set_limit(ma);
	printk(KERN_INFO "y2_chargelimit: ready\n");
	return 0;
}

static void __exit y2_chargelimit_exit(void)
{
	set_limit(-1);
}

module_init(y2_chargelimit_init);
module_exit(y2_chargelimit_exit);
MODULE_LICENSE("GPL");
MODULE_DESCRIPTION("Y2: charge current limit (/sys/module/y2_chargelimit/parameters/ma)");
