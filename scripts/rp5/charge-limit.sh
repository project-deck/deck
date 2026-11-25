#!/system/bin/sh
# Charge limiter with bypass ("charging separation") for Retroid Pocket 5.
# Installed to /data/adb/service.d/ so Magisk runs it at boot.
#
# Controls (Qualcomm SMB5 driver):
#   battery/charge_control_limit = charge_control_limit_max (10)
#       -> CHG_DISABLE vote: battery charging off, USB input stays on and
#          powers the system ("bypass"). Retroid ships this node 0444, so we
#          chmod it; the kernel store handler still works.
#   battery/input_suspend = 1
#       -> cuts USB input entirely; device runs from battery. Only used to
#          drain down when above STOP (e.g. plugged in at 100%).
#
# States:
#   charging : cap <= RESUME, normal charging until cap >= STOP
#   bypass   : RESUME < cap <= STOP, USB powers system, battery idle
#   drain    : cap > STOP, input suspended until cap <= STOP
# In bypass, if the load exceeds what USB supplies the battery slowly drains;
# at RESUME it charges back up to STOP.
#
# Config: /data/adb/charge-limit.conf (re-read every loop):
#   STOP=80  RESUME=75  ENABLED=1
# Log:    /data/local/tmp/charge-limit.log

CONF=/data/adb/charge-limit.conf
LOG=/data/local/tmp/charge-limit.log
P=/sys/class/power_supply/battery
SUSPEND=$P/input_suspend
CCL=$P/charge_control_limit
CAP=$P/capacity
INTERVAL=30

log() { echo "$(date '+%F %T') $*" >> "$LOG"; }

normal() { echo 0 > "$CCL"; echo 0 > "$SUSPEND"; }

# Never leave charging disabled if this script stops.
cleanup() { normal; log "exit: normal charging restored"; exit 0; }
trap cleanup TERM INT HUP

[ -f "$CONF" ] || printf 'STOP=80\nRESUME=75\nENABLED=1\n' > "$CONF"

until [ "$(getprop sys.boot_completed)" = "1" ]; do sleep 5; done

chmod 0644 "$CCL"
CCL_MAX=$(cat $P/charge_control_limit_max)
normal
log "started (ccl_max=$CCL_MAX)"
state=charging

# Write a node only if it differs, and say so (catches anything else
# resetting it, e.g. the thermal HAL or a stale instance of this script).
want() { [ "$(cat "$1")" = "$2" ] || { echo "$2" > "$1"; [ -n "$3" ] && log "re-asserted $1=$2"; }; }

# Apply the sysfs values for a state. Called every loop so the hardware
# always matches the state, not just on transitions.
apply() {
  case "$1" in
    charging) want "$CCL" 0 $2;         want "$SUSPEND" 0 $2 ;;
    bypass)   want "$SUSPEND" 0 $2;     want "$CCL" "$CCL_MAX" $2 ;;
    drain)    want "$CCL" 0 $2;         want "$SUSPEND" 1 $2 ;;
  esac
}

set_state() {
  if [ "$1" = "$state" ]; then apply "$1" log-drift; return; fi
  apply "$1"
  log "cap=$cap: $state -> $1"
  state=$1
}

while true; do
  STOP=80; RESUME=75; ENABLED=1
  . "$CONF"
  case "$STOP$RESUME" in *[!0-9]*|'') STOP=80; RESUME=75 ;; esac
  if [ "$STOP" -gt 100 ] || [ "$STOP" -lt 20 ] || [ "$RESUME" -ge "$STOP" ]; then
    STOP=80; RESUME=75
  fi

  cap=$(cat "$CAP")

  if [ "$ENABLED" != "1" ]; then
    set_state charging
  elif [ "$cap" -gt "$STOP" ]; then
    set_state drain
  elif [ "$cap" -le "$RESUME" ]; then
    set_state charging
  elif [ "$state" != charging ] || [ "$cap" -ge "$STOP" ]; then
    set_state bypass
  fi

  # Background sleep + wait so a TERM is handled immediately, not after 30s.
  sleep "$INTERVAL" & wait $!
done
