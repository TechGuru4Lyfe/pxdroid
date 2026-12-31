# Runs once per start of Android, see px.rc. Settings an emulated phone needs.
exec </dev/null >/dev/null 2>&1

# Tells Android to wait for slow apps instead of ending them, see patience/
patience() {
    while true; do
        until service check activity | grep -q ': found'; do sleep 1; done
        CLASSPATH=/odm/etc/px.jar app_process /system/bin pxdroid.Patience
        sleep 2
    done
}
patience &

# Android 9's modem software reports the address without its network, so the way out gets lost: put it back
routes() {
    until [ -e /sys/class/net/eth0/ifindex ]; do sleep 1; done
    t=$((1000 + $(cat /sys/class/net/eth0/ifindex)))
    ip route add 10.0.2.0/24 dev eth0 table $t
    ip route add default via 10.0.2.2 dev eth0 table $t
}
routes
{ ip monitor route | while read -r l; do case "$l" in *eth0*) routes ;; esac; done; } &

until service check settings | grep -q ': found'; do sleep 1; done
until settings put system screen_off_timeout 1800000 && [ "$(settings get system screen_off_timeout)" = 1800000 ]; do sleep 1; done
settings put secure immersive_mode_confirmations confirmed
settings put secure show_ime_with_hard_keyboard 1
until [ "$(getprop sys.boot_completed)" = 1 ]; do sleep 1; done
input keyevent 224

# On a busy start the shared storage misses its own five-second limit and stays away: ask for it again
for i in 1 2 3 4 5 6; do
    sleep 10
    sm list-volumes all | { r=0; while read -r id state x; do
        case "$id" in emulated*) case "$state" in mounted|checking) ;; *) r=1; sm mount "$id" ;; esac ;; esac
    done; exit $r; } && break
done
wait
