#!/system/bin/sh
echo "== uname"; cat /proc/version
echo "== config.gz"; ls -l /proc/config.gz 2>&1
if [ -f /proc/config.gz ]; then zcat /proc/config.gz | grep -E "^(CONFIG_MODULES|CONFIG_MODULE_SIG|CONFIG_MODVERSIONS|CONFIG_MODULE_FORCE_LOAD|CONFIG_MODULE_UNLOAD|CONFIG_KALLSYMS|CONFIG_KALLSYMS_ALL|CONFIG_QPNP_SMB5|CONFIG_QPNP_FG_GEN4|CONFIG_SMB1390|CONFIG_SMB1355|CONFIG_CFI|CONFIG_LTO|CONFIG_DEBUG_FS|CONFIG_KPROBES|CONFIG_LOCALVERSION|CONFIG_SECURITY_SELINUX_DEVELOP|CONFIG_STRICT_KERNEL_RWX)" ; zcat /proc/config.gz | grep -E "MODULE_SIG|MODVERSIONS|CFI_CLANG|LTO_CLANG" ; fi
echo "== modules loaded"; cat /proc/modules | head -40; echo "count: $(wc -l < /proc/modules)"
echo "== module dirs"; ls /vendor/lib/modules 2>&1 | head -40; ls /vendor_dlkm/lib/modules 2>&1 | head
echo "== kptr_restrict $(cat /proc/sys/kernel/kptr_restrict)"
echo 0 > /proc/sys/kernel/kptr_restrict
echo "== symbols"; grep -wE "find_votable|vote|get_effective_result|smblib_set_charge_param|smblib_masked_write|smblib_write|power_supply_get_by_name|module_layout" /proc/kallsyms | head -30
echo "== votables-related symbols"; grep -E " (CHG_DISABLE|chg_disable)" /proc/kallsyms | head
echo "== boot"; getprop ro.boot.slot_suffix; getprop ro.boot.verifiedbootstate; getprop ro.boot.flash.locked; getprop ro.boot.vbmeta.device_state; getprop ro.build.fingerprint; getprop ro.build.display.id
ls -l /dev/block/by-name/ 2>/dev/null | grep -E "boot|vendor_boot|dtbo|vbmeta" | awk '{print $(NF-2),$NF}'
