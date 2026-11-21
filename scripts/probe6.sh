#!/system/bin/sh
B=/sys/class/power_supply/battery
U=/sys/class/power_supply/usb
snap() { echo "  [$1] status=$(cat $B/status) batt=$(cat $B/current_now) usb_in=$(cat $U/input_current_now) vbat=$(cat $B/voltage_now) cap=$(cat $B/capacity) ccl=$(cat $B/charge_control_limit) susp=$(cat $B/input_suspend)"; }
echo 0 > $B/input_suspend; sleep 6; snap charging
echo "write without chmod:"; echo 10 > $B/charge_control_limit 2>&1; snap after-write
chmod 0644 $B/charge_control_limit; ls -l $B/charge_control_limit
echo 10 > $B/charge_control_limit 2>&1; echo "  write rc=$?"
sleep 6; snap ccl10; sleep 10; snap ccl10+16s; sleep 15; snap ccl10+31s
echo 0 > $B/charge_control_limit; sleep 6; snap ccl0
echo 1 > $B/input_suspend; sleep 3; snap back-to-limiter
