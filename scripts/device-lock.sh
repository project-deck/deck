#!/usr/bin/env bash
# Agents take turns on the deck (the test device) with this lock. Usage: scripts/device-lock.sh <command>
#
#   acquire [--wait SECS] [--note TEXT]   take the device, or renew your hold if you already have it.
#                                         With --wait, queue up and wait up to SECS (default: don't wait).
#                                         Exits 1 if the device is still busy.
#   release [--force]                     give it back. --force clears someone else's hold (only when the
#                                         user says so)
#   status                                who holds it and who's waiting
#
# You are identified by $DECK_LOCK_OWNER, else $T3CODE_THREAD_ID, else $CLAUDE_CODE_SESSION_ID.
# A hold expires DECK_LOCK_TTL seconds (default 20 min) after the last acquire, so a crashed agent
# can't keep the device. A waiter keeps its place in the queue for 60 s after its last attempt.
set -euo pipefail

DIR="${DECK_LOCK_DIR:-${XDG_RUNTIME_DIR:-/tmp}/deck-device-lock}"
TTL=${DECK_LOCK_TTL:-1200}
QUEUE_TTL=60
HOLDER="$DIR/holder"
mkdir -p "$DIR/queue"

die() { echo "device-lock: $*" >&2; exit 2; }
now() { date +%s; }
ago() { local s=$(( $(now) - $1 )); if (( s < 120 )); then echo "${s}s"; else echo "$(( s / 60 ))min"; fi; }
me() { printf '%s' "${DECK_LOCK_OWNER:-${T3CODE_THREAD_ID:-${CLAUDE_CODE_SESSION_ID:-}}}" | tr -c 'A-Za-z0-9._-' '_'; }

# Runs "$@" while holding a short mutex, so two agents never change the state at the same moment.
locked() { ( flock -w 10 9 || die "state is busy"; "$@" ) 9>"$DIR/mutex"; }

# holder file: owner, acquired, renewed, note (tab separated)
read_holder() {
    H_OWNER="" H_SINCE="" H_RENEWED="" H_NOTE=""
    [[ -f "$HOLDER" ]] && IFS=$'\t' read -r H_OWNER H_SINCE H_RENEWED H_NOTE < "$HOLDER" || true
    if [[ -n "$H_OWNER" ]] && (( H_RENEWED + TTL < $(now) )); then
        echo "device-lock: $H_OWNER's hold expired (last renewed $(ago "$H_RENEWED") ago)" >&2
        rm -f "$HOLDER"; H_OWNER=""
    fi
}

prune_queue() { find "$DIR/queue" -type f -mmin "+$(( (QUEUE_TTL + 59) / 60 ))" -delete 2>/dev/null || true; }
my_ticket() { ls "$DIR/queue" | grep -F ".$1" | head -1 || true; }
first_ticket() { ls "$DIR/queue" | sort | head -1; }

# Takes the device for $1 if it's free and nobody is ahead in the queue. $2: note, $3: 1 = join the queue.
try_take() {
    local who=$1 note=$2 queue=$3 t
    read_holder; prune_queue
    if [[ "$H_OWNER" == "$who" ]]; then
        printf '%s\t%s\t%s\t%s\n' "$who" "$H_SINCE" "$(now)" "${note:-$H_NOTE}" > "$HOLDER"; return 0
    fi
    t=$(my_ticket "$who")
    if (( queue )); then
        if [[ -n "$t" ]]; then touch "$DIR/queue/$t"; else t="$(date +%s%N).$who"; : > "$DIR/queue/$t"; fi
    fi
    [[ -z "$H_OWNER" ]] || return 1
    local first; first=$(first_ticket)
    [[ -z "$first" || "$first" == "$t" ]] || return 1
    printf '%s\t%s\t%s\t%s\n' "$who" "$(now)" "$(now)" "$note" > "$HOLDER"
    [[ -n "$t" ]] && rm -f "$DIR/queue/$t"
    return 0
}

status() {
    read_holder; prune_queue
    if [[ -n "$H_OWNER" ]]; then
        echo "held by $H_OWNER for $(ago "$H_SINCE")${H_NOTE:+ ($H_NOTE)}, expires in $(( (H_RENEWED + TTL - $(now) + 59) / 60 ))min unless renewed"
    else
        echo "free"
    fi
    local t; for t in $(ls "$DIR/queue" | sort); do echo "waiting: ${t#*.}"; done
}

release() {
    local who=$1 force=$2
    read_holder
    rm -f "$DIR/queue/"*".$who" 2>/dev/null || true
    if [[ -z "$H_OWNER" ]]; then echo "device-lock: not held"; return 0; fi
    if [[ "$H_OWNER" != "$who" && "$force" != 1 ]]; then
        echo "device-lock: held by $H_OWNER, not you (--force clears it)" >&2; return 1
    fi
    rm -f "$HOLDER"; echo "device-lock: released"
}

cmd=${1:-status}; shift || true
case "$cmd" in
    acquire)
        wait=0 note=""
        while (( $# )); do
            case "$1" in
                --wait) wait=$2; shift 2 ;;
                --note) note=$2; shift 2 ;;
                *) die "unknown option $1" ;;
            esac
        done
        who=$(me); [[ -n "$who" ]] || die "no owner: set DECK_LOCK_OWNER to a name of your own"
        deadline=$(( $(now) + wait )); queue=$(( wait > 0 ? 1 : 0 ))
        while true; do
            if locked try_take "$who" "$note" "$queue"; then echo "device-lock: the deck is yours ($who)"; exit 0; fi
            if (( $(now) >= deadline )); then
                echo "device-lock: busy, $(locked status | head -1)" >&2
                (( queue )) && echo "device-lock: you keep your place in the queue for ${QUEUE_TTL}s; run acquire --wait again" >&2
                exit 1
            fi
            sleep 5
        done ;;
    release)
        force=0; [[ "${1:-}" == "--force" ]] && force=1
        who=$(me); [[ -n "$who" || "$force" == 1 ]] || die "no owner: set DECK_LOCK_OWNER"
        locked release "$who" "$force" ;;
    status) locked status ;;
    *) die "unknown command $cmd (acquire, release, status)" ;;
esac
