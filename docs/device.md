# Device

| | |
|---|---|
| Model | Retroid Pocket 5 (`kona`, Snapdragon 865 / SM8250), 5000 mAh |
| Firmware | `RP5_V1.0.0.189` (2025-11-28): Android 13 system on an **Android 11 vendor** (API 30, VNDK 30) |
| Kernel | `4.19.157-perf`, built with clang 10, `/proc/config.gz` available |
| Root | Magisk 31. `/data/adb/service.d/` holds the [charge limiter](charging.md) |
| SELinux | Permissive |
| Bootloader | Unlocked (`orange` state). A/B slots, currently on `_b` |
| Boot partitions | `boot`, `init_boot`, `vendor_boot`, `dtbo`, `vbmeta` (each `_a`/`_b`) |
| Backup | `/data/local/tmp/kimg/boot_b.img` (stock `boot_b`, 96 MB) |

Retroid has no official Android 14+ update. The RP5 was discontinued on 2026-09-14.

## Access

- ADB works over USB or over Wi-Fi (`10.10.1.71:5555`). Run `adb devices -l` to see which.
- Root: `adb shell "su -c '...'"`. The device shell is `mksh` and doesn't do brace expansion. For anything non-trivial, push a script to `/data/local/tmp/` and run it with `sh`.
- `adb shell` cuts `su -c 'cd x; ...'` into separate arguments. Use absolute paths or a pushed script.

## Kernel facts

- Charger stack: `QPNP_SMB5`, `SMB1390` charge pump, `SMB1355` parallel charger, `QPNP_FG_GEN4` fuel gauge.
- Modules: `CONFIG_MODULES=y`, `MODVERSIONS=y`, `MODULE_SIG=y` but not enforced. Vendor modules are in `/vendor/lib/modules`.
- No debugfs. `/proc/kallsyms` needs `kptr_restrict=0`, which root can set temporarily.

## Upgrading Android

Every option wipes data, after which Magisk, the charge limiter and Deck have to be set up again.

- **Best path:** Ayn8250Dev's LineageOS tree for the RP5 (`android_device_retroidpocket_RP5`, branches `lineage-23.2` / `lineage-24.0`, i.e. Android 16/17). It builds its own vendor and kernel (4.19.325), so it fits retail units. As of 2026-11-21 it has no public builds and is still being worked on. This PC can build it. LineageOS's Health HAL may provide a built-in charge limit.
- **AshFall** (LineageOS 24 GSI) refuses `.189` retail firmware. It needs the pre-release `.31` firmware (A13 vendor, 5.15 kernel), and it dropped its charging separation feature.
- **Plain A17 GSI on the `.189` vendor:** probably won't boot, because A17 doesn't support a vendor this old. A15/A16 GSIs might work but are untested.
