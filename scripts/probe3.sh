#!/system/bin/sh
B=/sys/class/power_supply/battery
M=/sys/class/power_supply/main
U=/sys/class/power_supply/usb
echo "main values:"; for f in force_main_fcc force_main_icl main_fcc_max constant_charge_current_max current_max fcc_delta toggle_stat; do echo "  $f=$(cat $M/$f 2>&1)"; done
snap() { echo "  [$1] status=$(cat $B/status) batt=$(cat $B/current_now) usb_in=$(cat $U/input_current_now) vbat=$(cat $B/voltage_now) fcc=$(cat $B/constant_charge_current) susp=$(cat $B/input_suspend)"; }
echo 0 > $B/input_suspend; sleep 6; snap charging
echo "TEST: force_main_fcc=0"
echo 0 > $M/force_main_fcc 2>&1; echo "  wrote, reads back $(cat $M/force_main_fcc)"
sleep 5; snap f0; sleep 10; snap f0+15s
echo -1 > $M/force_main_fcc 2>&1; sleep 5; snap released
echo 1 > $B/input_suspend; sleep 3; snap back-to-limiter
