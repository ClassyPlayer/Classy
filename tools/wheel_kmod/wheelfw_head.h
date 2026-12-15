/*
 * The common part of y1_wheelfw.c and y2_wheelfw.c, before the player's patch tables (wheelfw_main.h is the rest).
 * The player's file defines before it: WFW_NAME (the module name, for the log), WFW_MODEL, WFW_INIT (the init
 * function's name), STOCK_LEN, STOCK_CRC, CLASSY_LEN and RESET_GPIO.
 * A change here changes the bytes of both modules: build both and update their hashes in scripts/build-rom.sh.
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

#define TAG_ADDR 0x1100		/* EEPROM: the version tag that the kernel's update compares */
#define TAG_LEN 17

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
/* A player with more than one known kernel (y2_wheelfw.c) makes STOCK_LEN, STOCK_CRC and CLASSY_LEN the values of the
 * kernel's firmware, and also defines CLASSY_MAX (the longest Classy firmware) and CLASSY_CRC (the CRC-32 that the
 * Classy firmware must have). */
#ifndef CLASSY_MAX
#define CLASSY_MAX CLASSY_LEN
#endif
static u8 classy_fw[CLASSY_MAX];

/* One change of the stock firmware: the bytes at addr must be old[]; they become new[]. */
struct change {
	u16 addr;
	u8 len;
	u8 old[9];
	u8 new[9];
};
