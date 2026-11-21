#!/system/bin/sh
echo 0 > /proc/sys/kernel/kptr_restrict
echo "== crc symbols in kallsyms"; grep -cE " __crc_" /proc/kallsyms
grep -wE "__crc_(vote|find_votable|kallsyms_lookup_name|module_layout|printk|power_supply_get_by_name|param_ops_int|param_ops_bool)" /proc/kallsyms
echo "== exported"; grep -wE "__ksymtab_(kallsyms_lookup_name|vote|find_votable)" /proc/kallsyms
echo "== modinfo rdbg.ko"; strings /vendor/lib/modules/rdbg.ko | grep -E "^vermagic=|^name=" 
echo "== kernel strings for votables"
for n in CHG_DISABLE USB_ICL FCC FV PL_DISABLE CHG_AWAKE; do :; done
echo "== selinux"; getenforce
echo "== kprobes/sysrq"; ls /proc/sys/kernel/ | grep -E "modules_disabled"; cat /proc/sys/kernel/modules_disabled
echo 2 > /proc/sys/kernel/kptr_restrict
