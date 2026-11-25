# Charging: limit and bypass

The RP5 stays docked for most of the day. Without intervention it sits at 100% with the charger holding the battery at 4.4 V, which wears it out fastest. `scripts/rp5/charge-limit.sh` keeps it at about 80%. While it's in that range, USB powers the device and the battery sits idle.

## How bypass works

The charger is the Qualcomm SMB5 (PM8150B) driver. It decides whether to charge by combining requests, which it calls "votes", from different parts of the driver. When one of them sets `CHG_DISABLE`, battery charging stops but USB input stays on, so USB powers the system.

The driver turns on `CHG_DISABLE` when the thermal throttle level is at its maximum:

```sh
chmod 0644 /sys/class/power_supply/battery/charge_control_limit   # ships as 0444
echo 10 > /sys/class/power_supply/battery/charge_control_limit    # 10 = charge_control_limit_max
```

Measured with a 900 mA PC USB port:

| | Battery current | USB input | Android status |
|---|---|---|---|
| Normal charging | +410 mA | 877 mA | Charging |
| Bypass (`charge_control_limit=10`) | ~0 mA | 350–700 mA (system load) | Not charging |
| `input_suspend=1` | −400 to −900 mA | 0 | Discharging |

Retroid ships the file read-only, but the kernel still accepts writes once root changes its mode. The [Jesty RP Charging Separation](https://github.com/JestyLabs/Jesty-RP-Charging-Separation) app writes the same file through Retroid's `PServerBinder` service, so it needs no root. That's how this control was found.

## The limiter

`scripts/rp5/charge-limit.sh` is installed to `/data/adb/service.d/charge-limit.sh`, and Magisk runs it at boot. It checks every 30 s:

| State | When | Controls written |
|---|---|---|
| `drain` | battery above `STOP` | `charge_control_limit=0`, `input_suspend=1`: runs on battery down to `STOP` |
| `bypass` | between `RESUME` and `STOP` | `input_suspend=0`, `charge_control_limit=10` |
| `charging` | at or below `RESUME`, until `STOP` | both 0 |

- If the load is more than USB can supply, the battery slowly drains in bypass. At `RESUME` it charges back up to `STOP`.
- It re-writes the values on every loop, so if anything else resets them (the thermal HAL, a stale copy of the script), it puts them back and logs it.
- On SIGTERM/INT/HUP it restores normal charging before exiting.
- It changes the file's mode itself, because the mode resets on every boot.

| File | Purpose |
|---|---|
| `/data/adb/charge-limit.conf` | `STOP=80`, `RESUME=75`, `ENABLED=1`. Re-read every loop, so no restart needed. Invalid values fall back to 80/75 |
| `/data/local/tmp/charge-limit.log` | Records state changes and re-applied values |

For a device that's almost always docked, `STOP=60` / `RESUME=55` is gentler. `ENABLED=0` restores normal charging.

### Operating it

```sh
# Status
adb shell "su -c 'sh /data/local/tmp/battery-status.sh; tail /data/local/tmp/charge-limit.log'"

# Restart after updating the script. Find the PID and kill it; don't use pkill -f (see below).
adb shell "su -c 'ps -A -o PID,ARGS'" | grep '[s]ervice.d/charge-limit'
adb shell "su -c 'kill <PID>'"
adb shell "su -c 'nohup sh /data/adb/service.d/charge-limit.sh >/dev/null 2>&1 &'"

# Uninstall
adb shell "su -c 'kill <PID>; rm /data/adb/service.d/charge-limit.sh /data/adb/charge-limit.conf'"
```

`pkill -f service.d/charge-limit.sh` also matches the `su -c` shell running it, which kills your own command partway through.

## What else was tried

| Control | Result |
|---|---|
| `battery/input_suspend` | Works, but cuts USB entirely, so the device runs on battery. Used only for `drain` |
| `qcom-battery/restrict_chg` + `restrict_cur=0` | Charge current reads 0, but about 420 mA keeps flowing |
| `main/force_main_fcc=0` | The driver shuts off USB input too, same as `input_suspend` |
| `main/force_main_icl`, `usb/ctm_current_max`, `usb/therm_icl_limit` | No effect on input current. `therm_icl_limit` adds to the current value, not replaces it; a reboot clears it |
| `battery/constant_charge_current`, `voltage_max`, `recharge_soc` | Read-only: no kernel write handler, so even root can't write them |
| debugfs (Qualcomm's override for internal charger settings) | Not built into this kernel |

The one-off test scripts behind these tables (`scripts/probe*.sh`, `scripts/kprobe*.sh`) were removed; they are in git history before the dev tool cleanup. They write to charger controls, so read one before running it.

### Kernel-level options (not needed)

- **Loadable module:** possible. `CONFIG_MODULE_SIG_FORCE` is off, so unsigned modules load (the kernel just marks itself as modified). `find_votable()` and `vote()` are exported. Vermagic: `4.19.157-perf SMP preempt mod_unload modversions aarch64`.
- **Custom kernel:** there's no public Android kernel source for the RP5 retail firmware. See [device.md](device.md).
