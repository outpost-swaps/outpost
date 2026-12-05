#!/usr/bin/env bash
# Leak watcher for a running Outpost (macOS): flags any connection from Outpost's processes that does not go to
# this computer, and any DNS lookup they ask the system for. Tor itself is the one process allowed out.
#
#   scripts/dev/watch-connections.sh <pattern> [log file]
#
# <pattern> matches the app's command line (e.g. the .app path or the data folder), and every child of a matching
# process is watched too (engine, ASB, monero-wallet-rpc, ...). Runs until Ctrl-C, then prints a summary.
# Exit status: 0 if nothing left this computer outside Tor, 1 if anything did.
#
# What counts as allowed: 127.0.0.0/8 and ::1 (Tor's SOCKS and control ports, the engine's local services).
# A home-network server the owner configured (e.g. 192.168.x.x) is reported as LOCAL-NET, not as a leak.
set -u
pattern=${1:?usage: watch-connections.sh <pattern> [log file]}
log=${2:-watch-connections.log}
: >"$log"
dnslog="$log.dns"
seen="$log.seen"
: >"$seen"
interval=2
# Self-test: WATCH_SELFTEST=1 treats loopback as a leak, to prove the detection end to end without sending
# anything off this computer.
selftest=${WATCH_SELFTEST:-0}

stamp() { date -u +%H:%M:%S; }

pids_of_app() {
  local roots all kids p
  roots=$(for p in $(pgrep -f -- "$pattern"); do
    [ "$p" = "$$" ] && continue
    ps -o command= -p "$p" 2>/dev/null | grep -q 'watch-connections' && continue
    echo "$p"
  done | tr '\n' ' ')
  all="$roots"
  kids="$roots"
  while [ -n "${kids// }" ]; do
    local next=""
    for p in $kids; do next="$next $(pgrep -P "$p" | tr '\n' ' ')"; done
    all="$all $next"
    kids="$next"
  done
  for p in $all; do
    # Tor is the process that is meant to go out.
    ps -o command= -p "$p" 2>/dev/null | grep -Eq '(^|/)tor( |$)' && continue
    echo "$p"
  done | sort -un
}

classify() {
  if [ "$selftest" = 1 ]; then echo leak; return; fi
  case "$1" in
    127.*|::1|localhost) echo ok ;;
    10.*|192.168.*|172.1[6-9].*|172.2[0-9].*|172.3[01].*|169.254.*|fe80:*|fd*|fc*) echo local-net ;;
    *) echo leak ;;
  esac
}

# DNS: macOS answers every lookup in mDNSResponder; it logs the asking process. Names are redacted in the
# unified log, but the asker is not, which is all this needs.
log stream --style compact --predicate 'process == "mDNSResponder" AND eventMessage CONTAINS "PID["' \
  >"$dnslog" 2>/dev/null &
dns_pid=$!

finish() {
  kill $dns_pid 2>/dev/null
  echo
  echo "== $(stamp) summary ($log)"
  leaks=$(grep -c ' LEAK ' "$log")
  locals=$(grep -c ' LOCAL-NET ' "$log")
  ids=$(echo "$seen_pids" | tr ' ' '\n' | grep -v '^$' | sort -un | paste -sd'|' -)
  dns=0
  # "DNSServiceCreateConnection START/STOP" is the process opening or closing its channel to mDNSResponder (system
  # frameworks do it at launch and quit); only the requests on it are lookups.
  if [ -n "$ids" ]; then
    grep -E "PID\[($ids)\]" "$dnslog" | grep -Ev 'DNSServiceCreate[A-Za-z]*Connection (START|STOP)' >"$dnslog.hits" || true
    dns=$(wc -l <"$dnslog.hits" | tr -d ' ')
  fi
  echo "connections outside this computer: $leaks"
  echo "home-network connections: $locals"
  echo "system DNS lookups by Outpost processes: $dns"
  [ "$dns" -gt 0 ] && head -20 "$dnslog.hits" | tee -a "$log"
  if [ "$leaks" -eq 0 ] && [ "$dns" -eq 0 ]; then echo "RESULT: nothing left this computer outside Tor"; exit 0; fi
  echo "RESULT: LEAK"; exit 1
}
seen_pids=""
trap finish INT TERM

echo "$(stamp) watching processes matching: $pattern (log $log)"
while :; do
  pids=$(pids_of_app)
  if [ -z "$pids" ]; then sleep "$interval"; continue; fi
  for p in $pids; do
    case " $seen_pids " in *" $p "*) ;; *) seen_pids="$seen_pids $p" ;; esac
  done
  # -n -P: no lookups by lsof itself; every TCP/UDP socket of the watched processes.
  lsof -n -P -a -p "$(echo $pids | tr ' ' ',')" -i 2>/dev/null | awk 'NR>1 {print $1, $2, $8, $9, $10}' |
  while read -r cmd pid proto name state; do
    case "$name" in *'->'*) remote=${name#*->} ;; *) continue ;; esac
    host=${remote%:*}; host=${host#[}; host=${host%]}
    kind=$(classify "$host")
    [ "$kind" = ok ] && continue
    key="$cmd $proto $remote"
    grep -qxF -- "$key" "$seen" && continue
    echo "$key" >>"$seen"
    tag=$([ "$kind" = leak ] && echo LEAK || echo LOCAL-NET)
    echo "$(stamp) $tag $cmd($pid) $proto $remote $state" | tee -a "$log"
  done
  sleep "$interval"
done
