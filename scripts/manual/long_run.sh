#!/usr/bin/env bash
# Two hours and more with sites, adult list and a cut app at once, a reading every four
# minutes. Run by hand with ANDROID_SERIAL set, after choosing the sites and the app in
# the debug build. The probe it reads through `run-as` must be a debuggable app
# called test.probe.
export MSYS_NO_PATHCONV=1
ADB="${ADB:-adb}"
S="$(mktemp -d)"
a(){ timeout 90 "$ADB" -s "${ANDROID_SERIAL:?}" "$@"; }
dump(){ a shell uiautomator dump /sdcard/fg.xml >/dev/null 2>&1; a shell cat /sdcard/fg.xml > $S/ui.xml; }
texts(){ dump; python -I -X utf8 -c "
import sys,re,xml.etree.ElementTree as E
for n in E.parse(sys.argv[1]).getroot().iter('node'):
    t=n.get('text') or n.get('content-desc')
    if t: print(('[sel] ' if n.get('selected')=='true' or n.get('checked')=='true' else '')+t, n.get('bounds'))
" "$S/ui.xml"; }
tap(){ dump; xy=$(python -I -X utf8 -c "
import sys,re,xml.etree.ElementTree as E
for n in E.parse(sys.argv[1]).getroot().iter('node'):
    if sys.argv[2] in (n.get('text'),n.get('content-desc')):
        a,b,c,d=map(int,re.findall(r'\d+',n.get('bounds')));print((a+c)//2,(b+d)//2);break
" "$S/ui.xml" "$1"); [ -z "$xy" ] && { echo "NOT FOUND: $1"; return 1; }; a shell input tap $xy; sleep 1.2; }
shot(){ a exec-out screencap -p > $S/$1.png; }
up(){ a shell input swipe 360 950 360 350 300; sleep 1; }
start_app(){ a shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $1/org.focusguard.app.MainActivity >/dev/null; sleep 4; }
P=io.github.divinio28.focusguard.debug
cat > $S/chk.sh <<'EOS'
res() { ping -c1 -W3 "$1" 2>&1 | head -1 | grep -q '^PING' && echo yes || echo no; }
web() { (printf 'GET / HTTP/1.0\r\nHost: example.com\r\n\r\n'; sleep 4) | timeout 10 nc example.com 80 2>&1 | head -1 | cut -c1-20; }
echo "adult=$(res pornhub.com) listed=$(res fr.wikipedia.org) other=$(res example.com) web=[$(web)]"
EOS
a push $S/chk.sh /data/local/tmp/chk.sh >/dev/null 2>&1
session() {
  start_app $P; tap Focus >/dev/null
  dump; grep -q '"New session"' $S/ui.xml && tap "New session" >/dev/null
  dump; grep -q '"15 minutes"' $S/ui.xml && tap "15 minutes" >/dev/null
  tap Start >/dev/null && echo "  session started" || echo "  session NOT started"
  a shell input keyevent HOME
}
pid0=$(a shell pidof $P | tr -d '\r'); echo "start $(date +%T) pid=$pid0"
for i in $(seq 1 26); do
  case $i in 1|6|11|16|21) session ;; esac
  sleep 240
  line=$(a shell sh /data/local/tmp/chk.sh | tr -d '\r')
  probe=$(a shell 'run-as test.probe sh -c "(printf x; sleep 3) | timeout 8 nc 1.1.1.1 80 2>&1 | head -1"' | tr -d '\r' | cut -c1-40)
  dl=$(a shell "(printf 'GET /__down?bytes=5000000 HTTP/1.0\r\nHost: speed.cloudflare.com\r\n\r\n'; sleep 20) | timeout 25 nc speed.cloudflare.com 80 | wc -c" | tr -d '\r')
  pid=$(a shell pidof $P | tr -d '\r')
  mem=$(a shell "dumpsys meminfo $P | grep -m1 'TOTAL PSS' " | awk '{print $3}')
  mtu=$(a shell 'ip addr show tun0 2>/dev/null | grep -o "mtu [0-9]*"' | tr -d '\r')
  crashes=$(a logcat -d -b crash | grep -c "Process: $P")
  notif=$(a shell "dumpsys notification --noredact" | grep -E "NotificationRecord.*$P" | grep -oE "id=[0-9]+" | tr '\n' ' ')
  echo "#$i $(date +%T) $line probe=[$probe] dl=$dl pid=$pid pss=${mem}K $mtu crashes=$crashes notif=$notif"
  if [ $((i % 6)) = 3 ]; then echo "  network off/on"; a shell 'svc wifi disable; svc data disable'; sleep 15; a shell 'svc wifi enable; svc data enable'; fi
  if [ $((i % 6)) = 5 ]; then echo "  screen off"; a shell input keyevent SLEEP; sleep 90; a shell 'input keyevent WAKEUP; wm dismiss-keyguard'; fi
done
echo "end $(date +%T)"
a shell dumpsys jobscheduler | grep -E "$P" | tail -30
start_app $P; tap Progress >/dev/null; texts | head -30
