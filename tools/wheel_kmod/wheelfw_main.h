/*
 * The common part of y1_wheelfw.c and y2_wheelfw.c, after the player's patch tables (wheelfw_head.h is the start).
 * The player's file defines before it: changes[] (the changes of the stock firmware) and PUT_HELPERS(fw) (copies its
 * new code into the free flash after the stock firmware), and after it module_init(WFW_INIT),
 * MODULE_LICENSE and MODULE_DESCRIPTION.
 *
 * The init: probe, install, trial or stock (see the player's file). It stops, and writes nothing, if the kernel's
 * firmware or tag is not the known stock one, or a patched place does not have the expected bytes. It always returns
 * -EAGAIN after the work, so the module never stays loaded.
 */
static unsigned long need(const char *name, int *missing)
{
	unsigned long a = kallsyms_lookup_name(name);

	if (!a) {
		printk(KERN_ERR WFW_NAME ": %s not found\n", name);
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
			printk(KERN_ERR WFW_NAME ": unexpected bytes at 0x%04x, stop\n", c->addr);
			return -EINVAL;
		}
		memcpy(classy_fw + c->addr, c->new, c->len);
	}
	PUT_HELPERS(classy_fw);
	return 0;
}

static void show_state(const char *when)
{
	u8 tag[TAG_LEN + 1], head[4];
	int r;

	memset(tag, 0, sizeof(tag));
	r = ee_read(TAG_ADDR, 0, tag, TAG_LEN);
	/* A flash read after the EEPROM read: the first flash reads after it do not give the flash (seen on a Y1 and a Y2) */
	memset(head, 0, sizeof(head));
	read_flash(0, head, sizeof(head));
	printk(KERN_INFO WFW_NAME ": %s: tag read %d '%s'; flash %02x %02x %02x %02x = stock %d, classy %d (0 = same)\n",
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
		printk(KERN_INFO WFW_NAME ": erase, write and verify: %d\n", r);
		if (!r)
			return 0;
	}
	return -EIO;
}

static int __init WFW_INIT(void)
{
	int missing = 0, r, wait, install, trial, stock;
	unsigned long update;
	u32 crc;

	install = !strcmp(mode, "install");
	trial = !strcmp(mode, "trial");
	stock = !strcmp(mode, "stock");
	if (!install && !trial && !stock && strcmp(mode, "probe")) {
		printk(KERN_ERR WFW_NAME ": unknown mode '%s'\n", mode);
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
		printk(KERN_ERR WFW_NAME ": not the known " WFW_MODEL " kernel (firmware CRC %08x, tag %s), stop\n", crc,
		       stock_tag ? "found" : "not found");
		return -ENODEV;
	}
	if (make_classy_fw())
		return -EINVAL;
	printk(KERN_INFO WFW_NAME ": mode %s, stock tag %.17s, classy firmware CRC %08x\n", mode, stock_tag,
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
	printk(KERN_INFO WFW_NAME ": connect %d\n", r);
	if (r)
		goto out;
	r = unlock();
	if (r) {
		printk(KERN_ERR WFW_NAME ": unlock %d\n", r);
		goto out;
	}
	show_state("before");
	if (install || trial || stock) {
		r = ee_erase(TAG_ADDR);
		printk(KERN_INFO WFW_NAME ": tag erase %d\n", r);
		if (r)
			goto out;
		r = stock ? flash(stock_fw, STOCK_LEN) : flash(classy_fw, CLASSY_LEN);
		if (!r && !trial) {
			r = ee_write(TAG_ADDR, 0, stock_tag, TAG_LEN);
			printk(KERN_INFO WFW_NAME ": tag write %d\n", r);
		}
		printk(KERN_INFO WFW_NAME ": result %d\n", r);
		show_state("after");
	}
out:
	reboot_soft();
	/* As update_probe: the controller starts its firmware again (the reads at once after it fail) */
	msleep(100);
	return -EAGAIN;
}
