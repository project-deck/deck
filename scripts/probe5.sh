#!/system/bin/sh
B=/sys/class/power_supply/battery
U=/sys/class/power_supply/usb
echo "orig ctm_current_max=$(cat $U/ctm_current_max) therm_icl_limit=$(cat $U/therm_icl_limit)"
OC=$(cat $U/ctm_current_max); OT=$(cat $U/therm_icl_limit)
snap() { echo "  [$1] batt=$(cat $B/current_now) usb_in=$(cat $U/input_current_now) ctm=$(cat $U/ctm_current_max) therm=$(cat $U/therm_icl_limit)"; }
echo 0 > $B/input_suspend; sleep 6; snap charging
for i in 400000 550000; do echo $i > $U/ctm_current_max; sleep 8; snap ctm=$i; done
echo $OC > $U/ctm_current_max; sleep 5; snap ctm-restored
for i in 400000 550000; do echo $i > $U/therm_icl_limit; sleep 8; snap therm=$i; done
echo $OT > $U/therm_icl_limit; sleep 5; snap therm-restored
echo 1 > $B/input_suspend; sleep 3; snap back-to-limiter
