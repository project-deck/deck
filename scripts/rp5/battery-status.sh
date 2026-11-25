#!/system/bin/sh
# Dump charging-related sysfs values (run as root on device)
P=/sys/class/power_supply
for f in battery/status battery/capacity battery/input_suspend battery/charge_control_limit \
  battery/charge_control_limit_max battery/constant_charge_current battery/constant_charge_current_max \
  battery/voltage_max battery/voltage_now battery/current_now battery/recharge_soc battery/charge_type \
  battery/temp battery/health battery/cycle_count battery/charge_full battery/charge_full_design \
  battery/charge_done bms/soh bms/voltage_max_design bms/battery_type bms/capacity_raw \
  usb/online usb/real_type usb/input_current_now usb/current_max usb/pd_active usb/voltage_now; do
  printf "%-38s %s\n" "$f" "$(cat $P/$f 2>&1)"
done
