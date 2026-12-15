/*
 * The common part of y1_wheelfw.c and y2_wheelfw.c, after the player's patch tables (wheelfw_head.h is the start).
 * The player's file defines before it: changes[] (the changes of the stock firmware) and PUT_HELPERS(fw) (copies its
 * new code into the free flash after the stock firmware), and after it module_init(WFW_INIT),
 * MODULE_LICENSE and MODULE_DESCRIPTION. A player with more than one known kernel (y2_wheelfw.c) also defines
 * WFW_PICK(tag) (finds the firmware of the kernel with this tag; 0 = not known) and N_CHANGES.
 *
 * The init: probe, install, trial or stock (see the player's file). It stops, and writes nothing, if the kernel's
 * firmware or tag is not the known stock one, or a patched place does not have the expected bytes (or, with
 * CLASSY_CRC, the Classy firmware is not the checked one). install also writes nothing when the controller has the
 * Classy firmware and the stock tag. It always returns -EAGAIN after the work, so the module never stays loaded.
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

#ifndef N_CHANGES
#define N_CHANGES ARRAY_SIZE(changes)
#endif

static int make_classy_fw(void)
{
	int i;

	memcpy(classy_fw, stock_fw, STOCK_LEN);
	memset(classy_fw + STOCK_LEN, 0, CLASSY_LEN - STOCK_LEN);
	for (i = 0; i < N_CHANGES; i++) {
		const struct change *c = &changes[i];

		if (memcmp(classy_fw + c->addr, c->old, c->len)) {
			printk(KERN_ERR WFW_NAME ": unexpected bytes at 0x%04x, stop\n", c->addr);
			return -EINVAL;
		}
		memcpy(classy_fw + c->addr, c->new, c->len);
	}
	PUT_HELPERS(classy_fw);
#ifdef CLASSY_CRC
	if ((crc32_le(~0, classy_fw, CLASSY_LEN) ^ ~0) != CLASSY_CRC) {
		printk(KERN_ERR WFW_NAME ": the Classy firmware (CRC %08x) is not the checked one, stop\n",
		       crc32_le(~0, classy_fw, CLASSY_LEN) ^ ~0);
		return -EINVAL;
	}
#endif
	return 0;
}

/* 1 when the flash has fw[]. The kernel's read gives no error, and its spt511x_flash_verify compares the byte of the
 * read before when a read fails (for example after a reset of the controller: the touch driver makes one when the
 * screen goes on). Here each byte starts as another value: a read that fails gives "not the same", never "the same". */
static int flash_has(const u8 *fw, u16 len)
{
	u16 i;
	u8 b;

	for (i = 0; i < len; i++) {
		b = ~fw[i];
		read_flash(i, &b, 1);
		if (b != fw[i])
			return 0;
	}
	return 1;
}

/* Shows the tag and the flash. Returns 1 when the tag in the EEPROM is the stock tag. */
static int show_state(const char *when)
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
	return !memcmp(tag, stock_tag, TAG_LEN);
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
		if (!r && !flash_has(fw, len))
			r = 7;	/* as flash_verify: not the same */
		printk(KERN_INFO WFW_NAME ": erase, write and verify: %d\n", r);
		if (!r)
			return 0;
	}
	return -EIO;
}

static int __init WFW_INIT(void)
{
	int missing = 0, r, wait, install, trial, stock, tag_ok;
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

#ifdef WFW_PICK
	/* More than one known kernel: the tag says which firmware the kernel has (STOCK_LEN and the others are then its
	 * values) */
	stock_tag = find_tag(update);
	if (!stock_tag || !WFW_PICK(stock_tag)) {
		printk(KERN_ERR WFW_NAME ": not a known " WFW_MODEL " kernel (wheel firmware tag %.17s), stop\n",
		       stock_tag ? (char *)stock_tag : "not found");
		return -ENODEV;
	}
#endif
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
	tag_ok = show_state("before");
	/* install when the Classy firmware and the stock tag are there (a boot script that does not see the marker):
	 * no erase and no write. The compare is after the flash reads of show_state, not at once after its EEPROM read. */
	if (install && tag_ok && flash_has(classy_fw, CLASSY_LEN)) {
		printk(KERN_INFO WFW_NAME ": the Classy firmware and the stock tag are there, nothing to write\n");
		goto out;
	}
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
