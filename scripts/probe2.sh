#!/system/bin/sh
B=/sys/class/power_supply/battery
Q=/sys/class/qcom-battery
snap() { echo "  [$1] status=$(cat $B/status) cur=$(cat $B/current_now) vbat=$(cat $B/voltage_now) fcc=$(cat $B/constant_charge_current) rchg=$(cat $Q/restrict_chg) rcur=$(cat $Q/restrict_cur)"; }
snap baseline
echo "TEST: restrict_cur=0, restrict_chg=1"
echo 0 > $Q/restrict_cur; echo 1 > $Q/restrict_chg
sleep 5; snap r0; sleep 10; snap r0+15s
echo "TEST: restrict_cur=500000"
echo 500000 > $Q/restrict_cur; sleep 6; snap r500
echo 0 > $Q/restrict_chg; sleep 5; snap restored
