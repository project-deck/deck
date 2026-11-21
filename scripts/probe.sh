#!/system/bin/sh
B=/sys/class/power_supply/battery
U=/sys/class/power_supply/usb
snap() { echo "  [$1] status=$(cat $B/status) cur=$(cat $B/current_now) usb_in=$(cat $U/input_current_now) vbat=$(cat $B/voltage_now) fcc=$(cat $B/constant_charge_current) susp=$(cat $B/input_suspend)"; }
snap baseline
echo "TEST 1: input_suspend=1"
echo 1 > $B/input_suspend; sleep 4; snap susp; echo 0 > $B/input_suspend; sleep 4; snap restored
echo "TEST 2: constant_charge_current=0"
echo 0 > $B/constant_charge_current; sleep 4; snap fcc0; sleep 4; snap fcc0+8s
echo 5325000 > $B/constant_charge_current; sleep 4; snap restored
