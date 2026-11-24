#!/usr/bin/env bash
# Build, run and install the Deck apps. Usage: scripts/deck.sh <command>
#
#   deck            build the dev APK, install it on the RP5 and open Deck
#   deck-release    the same with the R8-minified release APK
#   keyboard        build the Deck Keyboard dev APK, install it on the RP5 and make it the default keyboard
#   desktop         build the desktop app and run it here, in the foreground (Ctrl+C quits)
#   desktop-install build it and install it for this user: app menu entry, start at login
#                   (in the tray), then start it
#   desktop-stop    quit any running desktop app
#   desktop-uninstall  remove what desktop-install added (config in ~/.config/deck-desktop stays)
#
# The RP5 is found by model among `adb devices` (USB preferred over Wi-Fi); set DECK_SERIAL to pick one.
# Agents: installing takes your turn on the deck (scripts/device-lock.sh); release it when you're done.
set -euo pipefail
cd "$(dirname "$0")/.."

DIST=desktop/build/compose/binaries/main/app/Deck
PREFIX="${XDG_DATA_HOME:-$HOME/.local/share}"
INSTALL_DIR="$PREFIX/deck-desktop"
DESKTOP_FILE="$PREFIX/applications/dev.ryly.deck.desktop"
ICON_FILE="$PREFIX/icons/hicolor/scalable/apps/dev.ryly.deck.svg"
AUTOSTART_FILE="${XDG_CONFIG_HOME:-$HOME/.config}/autostart/dev.ryly.deck.desktop"

die() { echo "deck.sh: $*" >&2; exit 1; }

rp5() {
    if [[ -n "${DECK_SERIAL:-}" ]]; then echo "$DECK_SERIAL"; return; fi
    local usb="" net="" s
    for s in $(adb devices | awk 'NR > 1 && $2 == "device" { print $1 }'); do
        [[ "$(adb -s "$s" shell getprop ro.product.model 2>/dev/null | tr -d '\r')" == "Retroid Pocket 5" ]] || continue
        if [[ "$s" == *:* ]]; then net="${net:-$s}"; else usb="${usb:-$s}"; fi
    done
    [[ -n "$usb$net" ]] || die "no Retroid Pocket 5 in 'adb devices' (plug it in, or adb connect 10.10.1.71:5555)"
    echo "${usb:-$net}"
}

# Agents take turns on the deck (scripts/device-lock.sh). An agent waits for its turn before
# installing. Without an agent identity (you, from a terminal or a project button), it just warns.
take_device() {
    if [[ -n "${DECK_LOCK_OWNER:-${T3CODE_THREAD_ID:-${CLAUDE_CODE_SESSION_ID:-}}}" ]]; then
        scripts/device-lock.sh acquire --wait "${DECK_LOCK_WAIT:-540}" --note "$1" || die "the deck is busy; try again"
    else
        scripts/device-lock.sh status | grep -q '^held' && echo "deck.sh: note: an agent is testing on the deck ($(scripts/device-lock.sh status | head -1))" >&2
        return 0
    fi
}

install_apk() {
    local variant=$1 serial
    ./gradlew "assemble${variant^}"
    take_device "install $variant"
    serial=$(rp5)
    echo "Installing $variant on $serial"
    adb -s "$serial" install -r "app/build/outputs/apk/$variant/app-$variant.apk"
    # As Home: a plain start makes a second Deck, with its own state, beside the Home one.
    adb -s "$serial" shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n dev.ryly.deck/.MainActivity >/dev/null
}

stop_desktop() {
    local pids
    pids=$(pgrep -x Deck || true)
    [[ -z "$pids" ]] && return
    echo "Stopping the running desktop app"
    kill $pids
    for _ in $(seq 20); do pgrep -x Deck >/dev/null || return 0; sleep 0.25; done
    kill -9 $(pgrep -x Deck) 2>/dev/null || true
}

case "${1:-}" in
    deck) install_apk dev ;;
    deck-release) install_apk release ;;
    keyboard)
        ./gradlew :keyboard:assembleDev
        take_device "install Deck Keyboard"
        serial=$(rp5)
        echo "Installing Deck Keyboard on $serial"
        adb -s "$serial" install -r keyboard/build/outputs/apk/dev/keyboard-dev.apk
        ime=dev.ryly.deck.keyboard/.KeyboardService
        # Android takes a moment to see a freshly installed keyboard ("Unknown input method").
        for _ in $(seq 10); do
            adb -s "$serial" shell ime enable "$ime" 2>&1 | grep -q "enabled" && break
            sleep 0.5
        done
        adb -s "$serial" shell ime set "$ime"
        ;;
    desktop)
        ./gradlew :desktop:createDistributable
        stop_desktop # it holds port 47811
        exec "$DIST/bin/Deck"
        ;;
    desktop-install)
        ./gradlew :desktop:createDistributable
        stop_desktop
        rm -rf "$INSTALL_DIR"
        mkdir -p "$INSTALL_DIR" "$(dirname "$DESKTOP_FILE")" "$(dirname "$ICON_FILE")" "$(dirname "$AUTOSTART_FILE")"
        cp -r "$DIST" "$INSTALL_DIR/"
        cp desktop/icon.svg "$ICON_FILE"
        entry() {
            cat <<EOF
[Desktop Entry]
Type=Application
Name=Deck
Comment=Desktop companion for the Deck macro pad
Exec=$INSTALL_DIR/Deck/bin/Deck $1
Icon=$ICON_FILE
Categories=Utility;
StartupWMClass=dev-ryly-deck-desktop-MainKt
EOF
        }
        entry "" > "$DESKTOP_FILE"
        { entry "--hidden"; echo "X-GNOME-Autostart-enabled=true"; } > "$AUTOSTART_FILE"
        update-desktop-database -q "$(dirname "$DESKTOP_FILE")" 2>/dev/null || true
        setsid nohup "$INSTALL_DIR/Deck/bin/Deck" >/dev/null 2>&1 &
        echo "Installed to $INSTALL_DIR and started. It's in the app menu and starts at login (in the tray)."
        ;;
    desktop-stop) stop_desktop ;;
    desktop-uninstall)
        stop_desktop
        rm -rf "$INSTALL_DIR" "$DESKTOP_FILE" "$ICON_FILE" "$AUTOSTART_FILE"
        echo "Removed. Pairing and commands are kept in ~/.config/deck-desktop."
        ;;
    *) sed -n '2,14p' "$0" | sed 's/^# \{0,1\}//'; exit 1 ;;
esac
