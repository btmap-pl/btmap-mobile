# Runs celllock.c for BTMap, as root.
#
#   celllock.sh read <program> <sim>
#   celllock.sh unlock <program> <sim>
#   celllock.sh lock <program> <sim> <lte> <nr> <trial file> <id> <seconds>
#
# A new lock is on trial. BTMap writes its <id> to <trial file> before, and something else once the
# phone has service. If the <id> is still there after <seconds>, or the file is gone, the lock is taken
# off again. That is done from here, so that it also happens when BTMap was closed or stopped in the
# meantime. A newer lock puts its own <id> there, which this one then leaves alone.
action="$1" program="$2" sim="$3" lte="$4" nr="$5" trial="$6" id="$7" seconds="$8"

airplane() {
  cmd connectivity airplane-mode "$1" >/dev/null 2>&1 && return
  # Android 10 and older.
  if [ "$1" = enable ]; then value=1 state=true; else value=0 state=false; fi
  settings put global airplane_mode_on $value
  am broadcast -a android.intent.action.AIRPLANE_MODE --ez state $state >/dev/null 2>&1
}

# Some modems change the 4G lock only while 4G is off (3), so airplane mode goes on for a moment.
run() {
  "$program" "$@"
  code=$?
  [ $code -eq 3 ] || return $code
  [ "$(settings get global airplane_mode_on)" = 1 ] && return 3
  trap 'airplane disable' EXIT
  trap 'exit 3' HUP INT TERM
  airplane enable
  for wait in 2 2 3 3; do
    sleep $wait
    "$program" "$@"
    code=$?
    [ $code -eq 3 ] || break
  done
  airplane disable
  trap - EXIT HUP INT TERM
  return $code
}

case "$action" in
  read) "$program" read "$sim" ;;
  unlock) run unlock "$sim" ;;
  lock)
    command -v setsid >/dev/null || setsid() { "$@"; }
    setsid sh "$0" guard "$program" "$sim" - - "$trial" "$id" "$seconds" </dev/null >/dev/null 2>&1 &
    run lock "$sim" "$lte" "$nr"
    ;;
  guard)
    trap '' HUP
    sleep "$seconds"
    case "$(cat "$trial" 2>/dev/null)" in
      "" | "$id") run unlock "$sim" ;;
    esac
    ;;
  *) exit 2 ;;
esac
