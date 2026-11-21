#!/system/bin/sh
B=/sys/class/power_supply/battery
M=/sys/class/power_supply/main
U=/sys/class/power_supply/usb
snap() { echo "  [$1] status=$(cat $B/status) batt=$(cat $B/current_now) usb_in=$(cat $U/input_current_now) vbat=$(cat $B/voltage_now) icl=$(cat $M/force_main_icl)"; }
echo "force_main_fcc now: $(cat $M/force_main_fcc)"
echo 0 > $B/input_suspend; sleep 6; snap charging
for i in 300000 450000 550000 650000; do
  echo $i > $M/force_main_icl; sleep 8; snap icl=$i
done
echo -1 > $M/force_main_icl; sleep 5; snap released
echo 1 > $B/input_suspend; sleep 3; snap back-to-limiter
