#!/bin/bash
# Installe l'application sur l'émulateur, la lance et lance une recherche.
set -ex
out=$1
app=fr.bluebee.sonner
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
adb logcat -c
adb shell am start -W -n $app/.MainActivity
sleep 4
adb exec-out screencap -p > "$out/accueil.png"
tap() { # touche l'élément portant ce texte
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  read -r x y < <(adb shell cat /sdcard/ui.xml | python3 -c "
import re,sys
m=re.search(r'text=\"'+re.escape(sys.argv[1])+r'\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',sys.stdin.read())
a,b,c,d=map(int,m.groups());print((a+c)//2,(b+d)//2)" "$1")
  adb shell input tap "$x" "$y"
}
tap 'Rechercher mes balises'
sleep 3
adb exec-out screencap -p > "$out/autorisation.png"
for p in BLUETOOTH_SCAN BLUETOOTH_CONNECT ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION; do adb shell pm grant $app android.permission.$p; done
adb shell settings put secure location_mode 3
adb shell am force-stop $app
adb shell am start -W -n $app/.MainActivity
sleep 2
tap 'Rechercher mes balises'
sleep 19
tap 'Journal technique'
sleep 1
adb exec-out screencap -p > "$out/recherche.png"
adb logcat -d > "$out/logcat.txt"
adb shell pidof $app
! grep -q "FATAL EXCEPTION" "$out/logcat.txt"
